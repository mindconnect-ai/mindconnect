package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The one listener of a chat's page stream: it hears the session and every session beneath it for
 * as long as the stream lives (kept by {@link SessionStreams}, one per chat session, however many
 * pages listen), and tells a {@link Drawer} what to draw. Every turn of the chat gets a drawing,
 * from the event the turn begins with through every wait for an answer to its end — whoever
 * started the turn, and wherever its questions are answered. What a call of any turn of the tree
 * asks is drawn when it is told, as the turn service lists it then, and taken away once it is
 * answered or its turn has ended, with or without a turn of the chat under way: a sub-agent in the
 * background asks while the chat's own turn is over. What that list holds is drawn again when a
 * page attaches and when a turn of the tree stands still, so a question whose telling nobody
 * heard — asked between a page's rendering and its stream, or lost on the way — is on the page
 * all the same; the drawer draws a question once, however often it is told to
 * ({@link Drawer#asked}). The watch keeps nothing of the questions: a
 * page rendered at any moment reads the same list. The calls a turn was stopped with, or failed
 * with, are closed in the store once it has ended, and those results are told as any other: the
 * cards show what is stored, as a page rendered later does.
 *
 * <p>A turn that was under way when the watch began to hear the session — nobody listened when it
 * began — is drawn {@code late}: its drawing starts from what the session has stored, not from the
 * turn's beginning. It is drawn as soon as a page attaches, or at its next event.
 */
public final class TurnWatch implements AutoCloseable {

    /** Draws a chat on its stream. */
    public interface Drawer {

        /**
         * The drawing of one turn of the chat: what it returns hears every event and piece from here
         * on, each wait of the turn and its end.
         *
         * @param late the watch did not hear the turn begin
         */
        TurnListener draw(TurnId turn, boolean late);

        /**
         * A call of a turn of the tree asks this, and nobody has answered it yet: the question is
         * drawn. Told for a question more than once, and drawn once: what stands for it already is
         * replaced.
         */
        void asked(Interruption question);

        /**
         * A question waits no longer — it was answered, or the turn that asked has ended: what was
         * drawn for it goes.
         *
         * @param timedOut nobody answered within the time limit
         */
        void settled(String questionId, boolean timedOut);

        /**
         * A turn of the tree ended while no turn of the chat is drawn, or a call an ended turn of the
         * chat was stopped with has its result now: the chat is drawn as stored now.
         */
        void redraw();
    }

    private final SessionId chat;
    private final TurnService turnService;
    private final Drawer drawer;
    private final Subscription subscription;
    /** The turn under way when the watch began to hear the chat; null when there was none. */
    private final TurnId missed;
    /** The turn drawn now, and its drawing; both null while none is. */
    private TurnId drawn;
    private TurnListener drawing;

    public TurnWatch(SessionService sessionService, TurnService turnService, SessionId chat, Drawer drawer) {
        this.chat = chat;
        this.turnService = turnService;
        this.drawer = drawer;
        // Subscribed first: a turn that begins after the look is heard from its beginning.
        synchronized (this) {
            this.subscription = sessionService.listen(chat, new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    heard(event);
                }

                @Override
                public void delta(TurnDelta delta) {
                    heard(delta);
                }

                @Override
                public void waiting(Turn turn) {
                    stoodStill(turn);
                }

                @Override
                public void ended(Turn turn) {
                    over(turn);
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                    // The watch draws turns; what changes about the sessions the user's stream tells.
                }
            });
            this.missed = turnService.unfinishedTurn(chat).map(Turn::id).orElse(null);
        }
    }

    private synchronized void heard(TurnEvent event) {
        event.as(EventType.APPROVAL_REQUESTED).map(TurnInterruptionEvent::interruptionId)
                .or(() -> event.as(EventType.INPUT_REQUESTED).map(TurnInterruptionEvent::interruptionId))
                .ifPresent(this::asked);
        event.as(EventType.APPROVAL_RESOLVED).ifPresent(resolved -> drawer.settled(resolved.interruptionId(),
                resolved.resolution() == SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT));
        if (drawing == null && event.sessionId().equals(chat) && !event.ofSubAgent() && !event.endsTurn()) {
            if (closesEndedTurn(event)) {
                // Each result is told as its tool event, then as the stored message, which brings the list.
                if (event.is(EventType.MESSAGE_WRITTEN)) {
                    drawer.redraw();
                }
            } else {
                event.turnId().ifPresent(this::begin);
            }
        }
        if (drawing != null) {
            drawing.event(event);
        }
    }

    /**
     * A question was told: it is drawn as the turn service lists it, the list a page rendered now
     * draws from. One answered before the watch heard of it is listed no more and is not drawn.
     */
    private void asked(String questionId) {
        turnService.openInterruptions(chat).stream()
                .filter(open -> open.id().equals(questionId)).findFirst().ifPresent(drawer::asked);
    }

    /**
     * Whether the event is a result written into a turn that has ended: what closes a call the turn
     * was stopped or failed with, stored after the turn's end. Heard after the turn's drawing is
     * over, it begins no new one — the chat is drawn as stored now, the call's card with it; heard
     * before, it lands on the card as any result does.
     */
    private boolean closesEndedTurn(TurnEvent event) {
        boolean result = event.is(EventType.TOOL_CALL_RESULT) || event.is(EventType.TOOL_CALL_FAILED)
                || event.as(EventType.MESSAGE_WRITTEN)
                        .filter(written -> written.message().type() == TurnMessage.Type.TOOL_RESULT).isPresent();
        return result && event.turnId().flatMap(turnService::find).filter(turn -> turn.status().isFinal()).isPresent();
    }

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat) && !delta.ofSubAgent()) {
            begin(delta.turnId());
        }
        if (drawing != null) {
            drawing.delta(delta);
        }
    }

    private synchronized void stoodStill(Turn turn) {
        drawOpen();
        if (turn.id().equals(drawn)) {
            drawing.waiting(turn);
        }
    }

    /**
     * Any turn of the tree: what it asked and nobody answered goes with it — read from its messages,
     * since the turn service lists the questions of an ended turn no more —, and the drawing of the
     * chat's own turn ends.
     */
    private synchronized void over(Turn turn) {
        TurnHistory.openInterruptions(turn.sessionId(), turnService.messages(turn.sessionId(), turn.id()))
                .forEach(question -> drawer.settled(question.id(), false));
        if (turn.id().equals(drawn)) {
            drawing.ended(turn);
            drawn = null;
            drawing = null;
        } else if (drawing == null) {
            drawer.redraw();
        }
    }

    /**
     * A page attached to the chat's stream: a turn under way that is not drawn yet is drawn from now
     * on, and what waits in the tree is drawn — also what was asked after the page was rendered and
     * before anybody heard the chat.
     */
    public synchronized void pageAttached() {
        if (drawing == null) {
            turnService.unfinishedTurn(chat).ifPresent(turn -> begin(turn.id()));
        }
        drawOpen();
    }

    /** Draws what waits in the tree as the turn service lists it now, the list a page rendered now draws from. */
    private void drawOpen() {
        turnService.openInterruptions(chat).forEach(drawer::asked);
    }

    private void begin(TurnId turn) {
        drawn = turn;
        drawing = drawer.draw(turn, turn.equals(missed));
    }

    @Override
    public void close() {
        subscription.close();
    }
}

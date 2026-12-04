package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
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

import java.util.HashMap;
import java.util.Map;

/**
 * The one listener of a chat's page stream: it hears the session and every session beneath it for
 * as long as the stream lives (kept by {@link SessionStreams}, one per chat session, however many
 * pages listen), and tells a {@link Drawer} what to draw. Every turn of the chat gets a drawing,
 * from the event the turn begins with through every wait for an answer to its end — whoever
 * started the turn, and wherever its questions are answered. What any turn of the tree asks is
 * drawn when the turn stands still with it and taken away once it is answered or the turn has
 * ended, with or without a turn of the chat under way: a sub-agent in the background asks while
 * the chat's own turn is over. The calls a turn was stopped with are closed in the store once it
 * has ended, and those results are told as any other: the cards show what is stored, as a page
 * rendered later does.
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

        /** A turn of the tree stands still with this question: the question is drawn. */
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
    /** The questions that are drawn, each with the turn that asked it. */
    private final Map<String, TurnId> asked = new HashMap<>();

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
            // What was asked before the watch heard the chat stands on every page rendered since.
            turnService.openInterruptions(chat).forEach(question -> asked.put(question.id(), question.turnId()));
        }
    }

    private synchronized void heard(TurnEvent event) {
        event.as(EventType.APPROVAL_RESOLVED).ifPresent(resolved -> {
            asked.remove(resolved.interruptionId());
            drawer.settled(resolved.interruptionId(),
                    resolved.resolution() == SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT);
        });
        if (drawing == null && event.sessionId().equals(chat) && !event.ofSubAgent() && !event.endsTurn()) {
            if (closesStoppedTurn(event)) {
                drawer.redraw();
            } else {
                event.turnId().ifPresent(this::begin);
            }
        }
        if (drawing != null) {
            drawing.event(event);
        }
    }

    /**
     * Whether the event is a result written into a turn that has ended: what closes a call the turn
     * was stopped with, stored after the turn's end. Heard after the turn's drawing is over, it begins
     * no new one — the chat is drawn as stored now, the call's card with it; heard before, it lands
     * on the card as any result does.
     */
    private boolean closesStoppedTurn(TurnEvent event) {
        return event.as(EventType.MESSAGE_WRITTEN)
                        .filter(written -> written.message().type() == TurnMessage.Type.TOOL_RESULT).isPresent()
                && event.turnId().flatMap(turnService::find).filter(turn -> turn.status().isFinal()).isPresent();
    }

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat) && !delta.ofSubAgent()) {
            begin(delta.turnId());
        }
        if (drawing != null) {
            drawing.delta(delta);
        }
    }

    /** Any turn of the tree: what it asks and is not drawn yet is drawn, wherever the chat's own turn stands. */
    private synchronized void stoodStill(Turn turn) {
        for (Interruption question : turn.interruptions()) {
            if (asked.putIfAbsent(question.id(), question.turnId()) == null) {
                drawer.asked(question);
            }
        }
        if (turn.id().equals(drawn)) {
            drawing.waiting(turn);
        }
    }

    /** Any turn of the tree: what it asked goes with it, and the drawing of the chat's own turn ends. */
    private synchronized void over(Turn turn) {
        asked.entrySet().removeIf(question -> {
            boolean ofTurn = question.getValue().equals(turn.id());
            if (ofTurn) {
                drawer.settled(question.getKey(), false);
            }
            return ofTurn;
        });
        if (turn.id().equals(drawn)) {
            drawing.ended(turn);
            drawn = null;
            drawing = null;
        } else if (drawing == null) {
            drawer.redraw();
        }
    }

    /** A page attached to the chat's stream: a turn under way that is not drawn yet is drawn from now on. */
    public synchronized void pageAttached() {
        if (drawing == null) {
            turnService.unfinishedTurn(chat).ifPresent(turn -> begin(turn.id()));
        }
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

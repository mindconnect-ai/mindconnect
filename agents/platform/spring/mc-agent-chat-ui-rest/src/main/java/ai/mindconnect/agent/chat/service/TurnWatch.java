package ai.mindconnect.agent.chat.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The one listener of a chat's page stream: it hears the session and every session beneath it for
 * as long as the stream lives (kept by {@link SessionStreams}, one per chat session, however many
 * pages listen), and tells a {@link Drawer} what to draw. Every turn of the chat gets a drawing,
 * from the event the turn begins with through every wait for an answer to its end — whoever
 * started the turn, and wherever its questions are answered. The calls a turn was stopped with, or
 * failed with, are closed in the store once it has ended, and those results are told as any other:
 * the cards show what is stored, as a page rendered later does.
 *
 * <p>The open questions on the chat's pages are what {@link TurnService#getOpenInterruptions} lists,
 * of every turn of the tree, with or without a turn of the chat under way. The watch knows which
 * questions the pages show and looks at the list whenever it may have changed: a question is told or
 * answered, a turn stands still or ends, a page is rendered or attaches. Only what differs is drawn,
 * so a card that stays is never touched; a page that attaches is sent all of them once
 * ({@link Drawer#attached}), whatever it was rendered with.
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

        /** A question is open that the pages do not show yet: its card is added. */
        void asked(Interruption question);

        /**
         * A question the pages show waits no longer — it was answered, by somebody or the time
         * limit, or the turn that asked has ended: its card goes.
         */
        void settled(Interruption question);

        /** A page attached: what it shows of the questions becomes exactly these. No other page is sent anything. */
        void attached(SseEmitter page, List<Interruption> open);

        /**
         * A turn of the tree ended while no turn of the chat is drawn, or a call an ended turn of the
         * chat was stopped with has its result now: the chat is drawn as stored now.
         */
        void redraw();
    }

    private static final Logger log = LoggerFactory.getLogger(TurnWatch.class);

    private final SessionId chat;
    private final TurnService turnService;
    private final Drawer drawer;
    private final Subscription subscription;
    /** The turn under way when the watch began to hear the chat; null when there was none. */
    private final TurnId missed;
    /** The turn drawn now, and its drawing; both null while none is. */
    private TurnId drawn;
    private TurnListener drawing;
    /** The open questions the attached pages show. */
    private final List<Interruption> shown = new ArrayList<>();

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
            this.missed = turnService.findUnfinishedTurn(chat).map(Turn::id).orElse(null);
        }
    }

    private synchronized void heard(TurnEvent event) {
        event.as(EventType.MESSAGE_WRITTEN).map(TurnStreamEvent.MessageWritten::message)
                .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION).ifPresent(question -> questionsChanged());
        if (drawing == null && event.sessionId().equals(chat) && !event.ofSubAgent() && !event.endsTurn()) {
            if (event.turnId().filter(this::hasEnded).isPresent()) {
                // A call the turn was stopped with tells its result, or what it still asked: the chat is drawn
                // as stored, with the stored message, not with the tool event before it.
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

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat) && !delta.ofSubAgent() && !hasEnded(delta.turnId())) {
            begin(delta.turnId());
        }
        if (drawing != null) {
            drawing.delta(delta);
        }
    }

    private synchronized void stoodStill(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            drawing.waiting(turn);
        }
    }

    /**
     * Any turn of the tree: what it asked and nobody answered is listed no more, and the drawing of
     * the chat's own turn ends.
     */
    private synchronized void over(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            TurnListener ending = drawing;
            drawn = null;
            drawing = null;
            ending.ended(turn);
        } else if (drawing == null) {
            drawer.redraw();
        }
    }

    /**
     * A page attached to the chat's stream: a turn under way that is not drawn yet is drawn from now
     * on, and the page is sent the open questions — it may have been rendered before one was asked or
     * answered.
     */
    public synchronized void pageAttached(SseEmitter page) {
        if (drawing == null) {
            turnService.findUnfinishedTurn(chat).ifPresent(turn -> begin(turn.id()));
        }
        drawer.attached(page, drawOpen());
    }

    /** Looks at the questions on the way to a turn's drawing, which is told whatever comes of it: the next look puts the cards right. */
    private void questionsChanged() {
        try {
            drawOpen();
        } catch (RuntimeException e) {
            log.warn("The open questions of chat {} could not be drawn; they are with the next look", chat.value(), e);
        }
    }

    /**
     * Brings the attached pages to the questions the turn service lists now, sending only what differs.
     *
     * @return that list, which a page rendered now draws
     */
    public synchronized List<Interruption> drawOpen() {
        List<Interruption> open = turnService.getOpenInterruptions(chat);
        // Each noted once it is drawn: a card that could not be drawn is drawn with the next look.
        for (Interruption question : List.copyOf(shown)) {
            if (!holds(open, question)) {
                drawer.settled(question);
                shown.remove(question);
            }
        }
        for (Interruption question : open) {
            if (!holds(shown, question)) {
                drawer.asked(question);
                shown.add(question);
            }
        }
        return open;
    }

    /** By the question's message: a call that asks twice asks two questions. */
    private static boolean holds(List<Interruption> questions, Interruption question) {
        return questions.stream().anyMatch(other -> Objects.equals(other.messageId(), question.messageId()));
    }

    /** Whether the turn has ended: what is told of it afterwards begins no drawing, since no end would close it. */
    private boolean hasEnded(TurnId turn) {
        return turnService.findTurn(turn).filter(found -> found.status().isFinal()).isPresent();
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

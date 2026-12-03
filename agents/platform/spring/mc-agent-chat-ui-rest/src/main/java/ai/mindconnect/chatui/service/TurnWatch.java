package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

import java.util.Optional;

/**
 * The one thing that draws the turns of a chat session: it hears the session and every session beneath
 * it for as long as the session's stream lives (kept by {@link SessionStreams}, one per chat session,
 * however many pages listen), and hands every turn of the session to a drawing, from the event the
 * turn begins with through every wait for an answer to the event that ends it — whoever started the
 * turn, and wherever its questions are answered.
 *
 * <p>A turn that was under way when the watch began to hear the session — nobody listened when it
 * began — is drawn {@code late}: its drawing starts from what the session has stored, not from the
 * turn's beginning. It is drawn as soon as a page attaches, or at its next event.
 */
public final class TurnWatch implements AutoCloseable {

    /** Makes the drawing of one turn: what it returns hears every event and piece from here up to the turn's end. */
    @FunctionalInterface
    public interface Drawer {
        /** @param late the watch did not hear the turn begin */
        TurnListener draw(TurnId turn, boolean late);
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
                public void session(SessionLifecycleEvent event) {
                    // The watch draws turns; what changes about the sessions the user's stream tells.
                }
            });
            this.missed = turnService.unfinishedTurn(chat).map(Turn::id).orElse(null);
        }
    }

    private synchronized void heard(TurnEvent event) {
        Optional<TurnId> ownTurn = event.sessionId().equals(chat) && !event.ofSubAgent()
                ? event.turnId() : Optional.empty();
        if (drawing == null && ownTurn.isPresent() && !event.endsTurn()) {
            begin(ownTurn.get());
        }
        if (drawing == null) {
            return;
        }
        drawing.event(event);
        if (event.endsTurn() && ownTurn.filter(turn -> turn.equals(drawn)).isPresent()) {
            drawn = null;
            drawing = null;
        }
    }

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat) && !delta.ofSubAgent()) {
            begin(delta.turnId());
        }
        if (drawing != null) {
            drawing.delta(delta);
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

package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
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

    /** Makes the drawing of one turn: what it returns hears every event from here up to the turn's end. */
    @FunctionalInterface
    public interface Drawer {
        /** @param late the watch did not hear the turn begin */
        SessionEventListener draw(TurnId turn, boolean late);
    }

    private final SessionId chat;
    private final TurnService turnService;
    private final Drawer drawer;
    private final Subscription subscription;
    /** The turn under way when the watch began to hear the chat; null when there was none. */
    private final TurnId missed;
    /** The turn drawn now, and its drawing; both null while none is. */
    private TurnId drawn;
    private SessionEventListener drawing;

    public TurnWatch(SessionService sessionService, TurnService turnService, SessionId chat, Drawer drawer) {
        this.chat = chat;
        this.turnService = turnService;
        this.drawer = drawer;
        // Subscribed first: a turn that begins after the look is heard from its beginning.
        synchronized (this) {
            this.subscription = sessionService.subscribeIncludingChildSessions(chat, this::heard);
            this.missed = turnService.unfinishedTurn(chat).map(Turn::id).orElse(null);
        }
    }

    private synchronized void heard(SessionEvent event) {
        Optional<TurnId> ownTurn = event.sessionId().equals(chat) && !event.ofSubAgent()
                ? event.turnId() : Optional.empty();
        if (drawing == null && ownTurn.isPresent() && !event.endsTurn()) {
            begin(ownTurn.get());
        }
        if (drawing == null) {
            return;
        }
        drawing.onEvent(event);
        if (event.endsTurn() && ownTurn.filter(turn -> turn.equals(drawn)).isPresent()) {
            drawn = null;
            drawing = null;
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

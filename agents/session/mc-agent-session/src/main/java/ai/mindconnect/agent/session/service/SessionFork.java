package ai.mindconnect.agent.session.service;

import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Makes a session a copy of another that starts where its source stands. The session first, then
 * the source's whole turns in one append: a copy that was cut off is a session with nothing in it,
 * never one with half a conversation. What the copy is — its user, agent and metadata — is its
 * maker's business ({@code SessionSpec.forkOf}). The source's turn that has not ended stays the
 * source's, with what it asks; what waits for the source — steering messages, follow-ups — is kept
 * apart from the session and stays with it.
 */
public final class SessionFork {

    private final SessionStore sessionStore;
    private final Function<SessionId, Optional<Turn>> unfinishedTurn;

    /** @param unfinishedTurn the turn of a session that has not ended, if there is one */
    public SessionFork(SessionStore sessionStore, Function<SessionId, Optional<Turn>> unfinishedTurn) {
        this.sessionStore = sessionStore;
        this.unfinishedTurn = unfinishedTurn;
    }

    /** Keeps {@code copy} and gives it the whole turns of {@code source}; the copy as kept. */
    public Session keep(Session copy, SessionId source) {
        sessionStore.create(copy);
        Set<TurnId> underWay = unfinishedTurn.apply(source).map(turn -> Set.of(turn.id())).orElse(Set.of());
        sessionStore.copyWholeTurns(source, copy.id(), underWay);
        return copy;
    }
}

package ai.mindconnect.agent.session.service;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * A copy of a session that starts where its source stands. The session first, then its whole turns
 * in one append: a copy that was cut off is a session with nothing in it, never one with half a
 * conversation. User, agent and metadata go along; the names of the source's sub-agent sessions stay
 * behind, since the copy cannot reach those sessions and names its own. The source's turn that has
 * not ended stays the source's, with what it asks; what waits for the source — steering messages,
 * follow-ups — is kept apart from the session and stays with it.
 */
public final class SessionFork {

    private final SessionStore sessionStore;
    private final Function<SessionId, Optional<Turn>> unfinishedTurn;

    /** @param unfinishedTurn the turn of a session that has not ended, if there is one */
    public SessionFork(SessionStore sessionStore, Function<SessionId, Optional<Turn>> unfinishedTurn) {
        this.sessionStore = sessionStore;
        this.unfinishedTurn = unfinishedTurn;
    }

    /**
     * The copy of {@code source} under {@code parentId} (at the root when empty), as kept. {@code change} adjusts the copy before
     * it is kept, for whoever keeps more about a session than this level knows: the copy is never seen
     * with what it was not to have.
     */
    public Session copyOf(Session source, Optional<SessionId> parentId, UnaryOperator<Session> change) {
        Session copy = change.apply(new Session(SessionId.of(UUID.randomUUID().toString()), source.userId(),
                parentId, source.agent(), source.metadata(), Instant.now())
                .withoutMetadata(Session.SUB_AGENT_SESSION_NAMES));
        sessionStore.create(copy);
        Set<TurnId> underWay = unfinishedTurn.apply(source.id()).map(turn -> Set.of(turn.id())).orElse(Set.of());
        sessionStore.copyWholeTurns(source.id(), copy.id(), underWay);
        return copy;
    }
}

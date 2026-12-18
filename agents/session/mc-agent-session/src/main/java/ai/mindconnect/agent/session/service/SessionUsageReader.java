package ai.mindconnect.agent.session.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Counts what a session used from the messages it keeps: each round of each of its turns, as the
 * message it produced records it. Read whenever asked, so nothing is counted beside the session
 * that could disagree with it.
 */
public final class SessionUsageReader {

    private final SessionStore sessionStore;
    private final SessionRepository repository;
    private final Function<TurnId, Optional<Turn>> turn;

    /** @param turn the turn of an id as the turn service knows it; empty for one it has forgotten */
    public SessionUsageReader(SessionStore sessionStore, SessionRepository repository,
                              Function<TurnId, Optional<Turn>> turn) {
        this.sessionStore = sessionStore;
        this.repository = repository;
        this.turn = turn;
    }

    /** What the session's own turns used; not its sub-agents', nor the history a fork started with. */
    SessionUsage usage(SessionId sessionId) {
        Map<TurnId, Boolean> ofThisSession = new HashMap<>();
        return SessionUsage.of(sessionStore.getHistory(sessionId).stream()
                .filter(stored -> stored.message().turnId() == null || ofThisSession.computeIfAbsent(
                        stored.message().turnId(), turnId -> isTurnOf(sessionId, turnId)))
                .toList());
    }

    /** As {@link #usage}, together with that of every session under this one, however deep. */
    SessionUsage usageIncludingChildSessions(SessionId sessionId) {
        SessionUsage counted = usage(sessionId);
        for (Session child : repository.findByParent(sessionId)) {
            counted = counted.plus(usageIncludingChildSessions(child.id()));
        }
        return counted;
    }

    /**
     * Whether the turn ran in this session and not in the one it was forked from. A turn the turn
     * service does not know counts as the session's: what a fork was given stays counted once its
     * source is gone.
     */
    private boolean isTurnOf(SessionId sessionId, TurnId turnId) {
        return turn.apply(turnId).map(known -> known.sessionId().equals(sessionId)).orElse(true);
    }
}

package ai.mindconnect.namespace.access.check;

import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The installation's {@link AccessGuard} asked about a session by its id, as the checked session services ask
 * it: a session the current work may not {@link AccessAction#READ read} does not exist to it, one it may read
 * but not do more with refuses with {@link AccessDeniedException}, and one that does not exist is left to the
 * call, which answers that.
 */
final class SessionGuard {

    private final AccessGuard guard;
    private final Function<SessionId, Optional<Session>> sessions;

    /** @param sessions the session of an id as it is stored, whoever may read it */
    SessionGuard(AccessGuard guard, Function<SessionId, Optional<Session>> sessions) {
        this.guard = guard;
        this.sessions = sessions;
    }

    /** The guard asking about a session as the registry's {@link SessionRepository} stores it. */
    static SessionGuard of(PluginRegistry registry, AccessGuard guard) {
        return new SessionGuard(guard, session -> registry.find(SessionRepository.class)
                .flatMap(sessions -> sessions.findById(session)));
    }

    /**
     * Lets the call on {@code sessionId} pass where the current work may do {@code action} with it, or where
     * there is no such session.
     *
     * @throws ai.mindconnect.common.NotFoundException for a session it may not read, as for one that does not exist
     * @throws AccessDeniedException    for one it may read but not do {@code action} with
     */
    void require(SessionId sessionId, AccessAction action) {
        Optional<AccessResource.Session> found = resource(sessionId);
        if (found.isEmpty()) {
            return;
        }
        if (!guard.allows(AccessAction.READ, found.get())) {
            throw new NotFoundException("There is no session " + sessionId.value());
        }
        if (action != AccessAction.READ) {
            guard.require(action, found.get());
        }
    }

    /** Whether the session exists and the current work may not read it, so that it must not learn it is there. */
    boolean hides(SessionId sessionId) {
        return resource(sessionId).filter(session -> !guard.allows(AccessAction.READ, session)).isPresent();
    }

    /** Whether the current work may read {@code session}. */
    boolean reads(Session session) {
        return guard.allows(AccessAction.READ, AccessResource.Session.of(session.id(), session.userId()));
    }

    private Optional<AccessResource.Session> resource(SessionId sessionId) {
        return sessionId == null ? Optional.empty() : sessions.apply(sessionId)
                .map(session -> AccessResource.Session.of(session.id(), session.userId()));
    }
}

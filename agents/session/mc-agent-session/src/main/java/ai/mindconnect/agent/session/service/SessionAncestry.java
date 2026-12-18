package ai.mindconnect.agent.session.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Which sessions a session stands under, up to the top of its tree — what the hub chooses a
 * session's listeners by. Read from the store once for each session and kept: a session's parent
 * never changes.
 */
final class SessionAncestry {

    private final SessionStore sessionStore;
    private final ScopeSupplier scope;
    /** For each session, the sessions it is under, nearest first. */
    private final Map<String, List<SessionId>> ancestors = new ConcurrentHashMap<>();

    /** @param sessionStore where a session's parent is looked up */
    SessionAncestry(SessionStore sessionStore, ScopeSupplier scope) {
        this.sessionStore = sessionStore;
        this.scope = scope;
    }

    /** The sessions this one is under, nearest first. */
    List<SessionId> above(Session session) {
        return ancestors.computeIfAbsent(scope.namespace().value() + "/" + session.id().value(), id -> {
            List<SessionId> above = new ArrayList<>();
            Optional<SessionId> parentId = session.parentId();
            while (parentId.isPresent()) {
                above.add(parentId.get());
                parentId = parentId.flatMap(sessionStore::findById).flatMap(Session::parentId);
            }
            return List.copyOf(above);
        });
    }

    /** The session at the top of the tree this one is in. */
    SessionId rootOf(Session session) {
        List<SessionId> above = above(session);
        return above.isEmpty() ? session.id() : above.get(above.size() - 1);
    }

    /** As {@link #rootOf(Session)}; the session itself, for one nobody knows. */
    SessionId rootOf(SessionId sessionId) {
        return sessionStore.findById(sessionId).map(this::rootOf).orElse(sessionId);
    }

    Optional<Session> find(SessionId sessionId) {
        return sessionStore.findById(sessionId);
    }

    /** Lets go of what is kept for a session that is gone, in the namespace current now. */
    void forget(Session session) {
        ancestors.remove(scope.namespace().value() + "/" + session.id().value());
    }
}

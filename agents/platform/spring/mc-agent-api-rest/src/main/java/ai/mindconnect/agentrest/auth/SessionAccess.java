package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The one question every session-addressed endpoint asks before it does
 * anything: may the caller see this session? A session id is not a secret —
 * it travels in URLs, logs and client state — so the id alone must not open a
 * session. A session the caller may not see is reported exactly like one that
 * does not exist.
 */
@Component
public class SessionAccess {

    private final PluginRegistry registry;
    private final Oversight oversight;

    public SessionAccess(PluginRegistry registry, Oversight oversight) {
        this.registry = registry;
        this.oversight = oversight;
    }

    /** The session, if it exists and belongs to {@code caller}. */
    public Optional<ManagedSession> owned(SessionId sessionId, UserId caller) {
        return existing(registry.get(SessionManagement.class), sessionId)
                .filter(session -> session.isOwnedBy(caller));
    }

    /** The session, or a 404 for the request when it does not exist or is not the caller's. */
    public ManagedSession requireOwned(SessionId sessionId, UserId caller) {
        return owned(sessionId, caller)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such session"));
    }

    /**
     * The session, if it exists and {@code caller} owns it or oversees others
     * in its namespace ({@link Oversight}) — for what an operator inspects
     * (usage, memory, traces) rather than what only the owner does. A session
     * is found only in the namespace the request works in, so that namespace
     * is the session's.
     */
    public Optional<ManagedSession> ownedOrAdministered(SessionId sessionId, UserId caller) {
        return existing(registry.get(SessionManagement.class), sessionId)
                .filter(session -> session.isOwnedBy(caller) || oversight.overseesOthers(caller));
    }

    /**
     * The session, or empty where there is none: the one place where the management's refusal of an
     * unknown id becomes the "not there" a request is answered with, so no endpoint catches it itself.
     */
    public static Optional<ManagedSession> existing(SessionManagement sessionManagement, SessionId sessionId) {
        try {
            return Optional.of(sessionManagement.getSession(sessionId));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

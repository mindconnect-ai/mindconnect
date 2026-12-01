package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;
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

    public SessionAccess(PluginRegistry registry) {
        this.registry = registry;
    }

    /** The session, if it exists and belongs to {@code caller}. */
    public Optional<ManagedSession> owned(SessionId sessionId, UserId caller) {
        return registry.get(SessionManagement.class)
                .find(sessionId)
                .filter(session -> session.isOwnedBy(caller));
    }

    /** The session, or a 404 for the request when it does not exist or is not the caller's. */
    public ManagedSession requireOwned(SessionId sessionId, UserId caller) {
        return owned(sessionId, caller)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such session"));
    }

    /**
     * The session, if it exists and {@code caller} owns it or is an admin of
     * its namespace — for what an operator inspects (usage, memory, traces)
     * rather than what only the owner does. A session is found only in the
     * namespace the request works in, so that namespace is the session's.
     * Without a namespace service there are no admins, and only the owner gets it.
     */
    public Optional<ManagedSession> ownedOrAdministered(SessionId sessionId, UserId caller) {
        return registry.get(SessionManagement.class)
                .find(sessionId)
                .filter(session -> session.isOwnedBy(caller) || administers(caller));
    }

    private boolean administers(UserId caller) {
        if (caller == null) return false;
        Optional<NamespaceService> namespaceService = registry.find(NamespaceService.class);
        Optional<ScopeSupplier> scope = registry.find(ScopeSupplier.class);
        return namespaceService.isPresent() && scope.isPresent()
                && namespaceService.get().isAdmin(caller, scope.get().namespace());
    }
}

package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The one answer to "may this caller see and manage what other users left in
 * the namespace the request works in" — their sessions' usage, working memory,
 * traces and to-dos, and what agents remember about them.
 *
 * <p>An admin of the namespace may. The open default namespace, which makes
 * every signed-in user an admin until admins are named, is the exception
 * while sign-in is on: there each user is admin of the shared configuration
 * but sees only their own data, because several people may sign in. Without
 * sign-in every request is the one dev user, and nothing changes for it.
 * Without a namespace service there are no admins, and nobody may.
 */
@Component
public class Oversight {

    private final PluginRegistry registry;
    private final boolean authEnabled;

    public Oversight(PluginRegistry registry, @Value("${mindconnect.auth.enabled:false}") boolean authEnabled) {
        this.registry = registry;
        this.authEnabled = authEnabled;
    }

    /** Whether {@code caller} sees other users' data in the namespace the request works in. */
    public boolean overseesOthers(UserId caller) {
        Optional<ScopeSupplier> scope = registry.find(ScopeSupplier.class);
        return scope.isPresent() && overseesOthers(caller, scope.get().namespace());
    }

    /** Whether {@code caller} sees other users' data in {@code namespace}: for work off a request, which no scope binds. */
    public boolean overseesOthers(UserId caller, Namespace namespace) {
        if (caller == null || namespace == null) return false;
        Optional<NamespaceService> found = registry.find(NamespaceService.class);
        if (found.isEmpty()) return false;
        NamespaceService namespaceService = found.get();
        if (!namespaceService.isAdmin(caller, namespace)) return false;
        boolean openDefault = namespace.equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen();
        return !(openDefault && authEnabled);
    }

    /** Whether {@code caller} sees data that belongs to {@code owner}: their own, or as one who oversees others. */
    public boolean sees(UserId caller, UserId owner) {
        if (caller == null) return false;
        return caller.equals(owner) || overseesOthers(caller);
    }
}

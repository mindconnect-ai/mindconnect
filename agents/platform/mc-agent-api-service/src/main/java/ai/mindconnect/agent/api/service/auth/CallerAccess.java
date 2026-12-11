package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.Optional;

/**
 * The installation's access policy asked for the caller of a request, as the registry provides it with the
 * principal resolver. A request without a caller may do nothing: nobody is never the system. On a registry
 * without a policy — a host that wires only some services — a caller reaches only what is theirs.
 */
record CallerAccess(PluginRegistry registry) {

    /** Whether {@code caller} may do {@code action} with {@code what} in the namespace the request works in. */
    boolean allows(UserId caller, AccessAction action, AccessResource what) {
        Namespace namespace = registry.find(ScopeSupplier.class).map(ScopeSupplier::namespace).orElse(Namespace.DEFAULT);
        return allows(caller, namespace, action, what);
    }

    /** Whether {@code caller} may do {@code action} with {@code what} in {@code namespace}. */
    boolean allows(UserId caller, Namespace namespace, AccessAction action, AccessResource what) {
        if (caller == null || namespace == null) {
            return false;
        }
        Optional<AccessPolicy> policy = registry.find(AccessPolicy.class);
        if (policy.isEmpty()) {
            return what.ownerIfAny().filter(caller::equals).isPresent();
        }
        // The request's scope carries the caller's token groups; those count for the caller alone.
        Scope scope = TokenGroupAttribute.forUser(registry.find(ScopeSupplier.class).map(ScopeSupplier::get)
                .orElseGet(() -> Scope.of(namespace)).withNamespace(namespace), caller);
        AccessPrincipal who = registry.find(PrincipalResolver.class).map(resolver -> resolver.principalOf(scope))
                .orElseGet(() -> AccessPrincipal.of(scope));
        return policy.get().allows(who, action, what);
    }
}

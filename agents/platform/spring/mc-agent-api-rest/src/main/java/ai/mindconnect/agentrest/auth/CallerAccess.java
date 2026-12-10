package ai.mindconnect.agentrest.auth;

import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.namespace.access.service.DefaultAccessRules;
import ai.mindconnect.namespace.access.service.GroupPrincipalResolver;
import ai.mindconnect.namespace.access.service.NamespaceGroupProvider;
import ai.mindconnect.namespace.access.service.RuleAccessPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The installation's access policy asked for the caller of a request: what the runtime's access plugin
 * provides, or — on a registry without one, as a host that wires only some services has — the default
 * rules over the namespace roles. A request without a caller may do nothing: nobody is never the system.
 *
 * @param openDefaultOverseers for the default rules only: whether the users of the open default namespace
 *                             oversee each other's sessions, which holds while sign-in is off
 */
record CallerAccess(PluginRegistry registry, boolean openDefaultOverseers) {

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
        AccessPrincipal who = registry.find(PrincipalResolver.class).orElseGet(this::defaultResolver)
                .principalOf(Scope.of(namespace, caller));
        return registry.find(AccessPolicy.class).orElseGet(CallerAccess::defaultPolicy).allows(who, action, what);
    }

    private PrincipalResolver defaultResolver() {
        return new GroupPrincipalResolver(List.of(
                new NamespaceGroupProvider(() -> registry.find(NamespaceService.class), openDefaultOverseers)));
    }

    private static AccessPolicy defaultPolicy() {
        return new RuleAccessPolicy(DefaultAccessRules.of(false), List.of());
    }
}

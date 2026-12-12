package ai.mindconnect.namespace.access.service;

import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;

/** The guard over a policy and a resolver, in the scope the supplier answers at each call. */
public final class ScopedAccessGuard implements AccessGuard {

    /**
     * The guard as {@code registry}'s default, in the scope of its {@link ScopeSupplier} — the program's own,
     * {@link Scope#local()}, where there is none — with the {@link AccessFilterSupplier} the stores
     * filter their lists by, the {@link AccessGrantFollower} that keeps the grants with the definitions they
     * name, and the {@link ToolAccessHook}, in that scope.
     */
    public static void hookInto(PluginRegistry registry) {
        Supplier<Scope> scope = () -> registry.find(ScopeSupplier.class).map(ScopeSupplier::get).orElseGet(Scope::local);
        registry.provideDefault(AccessGuard.class, () -> new ScopedAccessGuard(scope,
                registry.get(PrincipalResolver.class), registry.get(AccessPolicy.class)));
        registry.provideDefault(AccessGrantFollower.class, () -> new ScopedAccessGrantFollower(scope,
                registry.get(PrincipalResolver.class), registry.get(AccessPolicy.class),
                () -> registry.find(NamespaceService.class)));
        registry.provideDefault(AccessFilterSupplier.class, () -> new ScopedAccessFilterSupplier(scope,
                registry.get(PrincipalResolver.class), registry.get(AccessPolicy.class)));
        ToolAccessHook.hookInto(registry, scope);
    }

    private final Supplier<Scope> scope;
    private final PrincipalResolver principalResolver;
    private final AccessPolicy policy;

    public ScopedAccessGuard(Supplier<Scope> scope, PrincipalResolver principalResolver, AccessPolicy policy) {
        this.scope = scope;
        this.principalResolver = principalResolver;
        this.policy = policy;
    }

    @Override
    public boolean allows(AccessAction action, AccessResource what) {
        return policy.allows(principalResolver.principalOf(scope.get()), action, what);
    }

    @Override
    public boolean allows(UserId user, AccessAction action, AccessResource what) {
        return policy.allows(principalResolver.principalOf(TokenGroupAttribute.forUser(scope.get(), user)), action, what);
    }

    @Override
    public void require(AccessAction action, AccessResource what) {
        AccessPrincipal who = principalResolver.principalOf(scope.get());
        policy.require(who, action, what);
    }
}

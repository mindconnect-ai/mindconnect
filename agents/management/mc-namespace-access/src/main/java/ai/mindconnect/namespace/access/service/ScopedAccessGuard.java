package ai.mindconnect.namespace.access.service;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The guard over a policy and a resolver, in the scope the supplier answers at each call. A definition
 * renamed or deleted takes its grants along in the namespace's record, through the namespace service where
 * there is one; a change that moves or removes any is told to the policy.
 */
public final class ScopedAccessGuard implements AccessGuard {

    /**
     * The guard as {@code registry}'s default, in the scope of its {@link ScopeSupplier} — the program's own,
     * {@link Scope#local()}, where there is none — with the {@link AccessFilterSupplier} the stores
     * filter their lists by and the {@link ToolAccessHook}, in that scope.
     */
    public static void hookInto(PluginRegistry registry) {
        Supplier<Scope> scope = () -> registry.find(ScopeSupplier.class).map(ScopeSupplier::get).orElseGet(Scope::local);
        registry.provideDefault(AccessGuard.class, () -> new ScopedAccessGuard(scope,
                registry.get(PrincipalResolver.class), registry.get(AccessPolicy.class),
                () -> registry.find(NamespaceService.class)));
        registry.provideDefault(AccessFilterSupplier.class, () -> new ScopedAccessFilterSupplier(scope,
                registry.get(PrincipalResolver.class), registry.get(AccessPolicy.class)));
        ToolAccessHook.hookInto(registry, scope);
    }

    private final Supplier<Scope> scope;
    private final PrincipalResolver principalResolver;
    private final AccessPolicy policy;
    private final Supplier<Optional<NamespaceService>> namespaceService;

    public ScopedAccessGuard(Supplier<Scope> scope, PrincipalResolver principalResolver, AccessPolicy policy,
                             Supplier<Optional<NamespaceService>> namespaceService) {
        this.scope = scope;
        this.principalResolver = principalResolver;
        this.policy = policy;
        this.namespaceService = namespaceService;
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

    @Override
    public void renamed(AccessResource from, AccessResource to) {
        String oldName = AccessGrant.nameOf(from);
        String newName = AccessGrant.nameOf(to);
        if (Objects.equals(oldName, newName)) {
            return;
        }
        AccessGrant.Kind.of(from.getClass()).ifPresent(kind -> keep(to, "renamed from " + oldName,
                ns -> ns.withGrantsRenamed(kind, oldName, newName)));
    }

    @Override
    public void deleted(AccessResource what) {
        AccessGrant.Kind.of(what.getClass()).ifPresent(kind -> keep(what, "deleted, its grants with it",
                ns -> ns.withoutGrants(kind, AccessGrant.nameOf(what))));
    }

    @Override
    public void changed(AccessResource what, String change) {
        policy.changed(AccessChange.of(principalResolver.principalOf(scope.get()), what, change));
    }

    /** Saves {@code edit} of the grants where it changes any, and tells the policy. */
    private void keep(AccessResource what, String change, UnaryOperator<NamespaceDefinition> edit) {
        Scope current = scope.get();
        namespaceService.get().ifPresent(service -> service.findNamespace(current.namespace())
                .filter(namespace -> !edit.apply(namespace).grants().equals(namespace.grants()))
                .ifPresent(namespace -> {
                    service.changeAccess(current.namespace(), edit);
                    policy.changed(AccessChange.of(principalResolver.principalOf(current), what, change));
                }));
    }
}

package ai.mindconnect.namespace.access.service;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The grants of the namespace in the scope the supplier answers at each call, kept with the definitions they
 * name: a definition renamed or deleted takes its grants along in the namespace's record, through the
 * namespace service where there is one, and a change that moves or removes any is told to the policy, as the
 * scope's principal's, as is every write of a definition it is told. It decides nothing and refuses nothing: the caller has asked the guard about the
 * resource before it wrote, and is trusted.
 */
public final class ScopedAccessGrantFollower implements AccessGrantFollower {

    private final Supplier<Scope> scope;
    private final PrincipalResolver principalResolver;
    private final AccessPolicy policy;
    private final Supplier<Optional<NamespaceService>> namespaceService;

    public ScopedAccessGrantFollower(Supplier<Scope> scope, PrincipalResolver principalResolver, AccessPolicy policy,
                                     Supplier<Optional<NamespaceService>> namespaceService) {
        this.scope = scope;
        this.principalResolver = principalResolver;
        this.policy = policy;
        this.namespaceService = namespaceService;
    }

    @Override
    public void onRenamed(AccessResource from, AccessResource to) {
        String oldName = AccessGrant.nameOf(from);
        String newName = AccessGrant.nameOf(to);
        if (Objects.equals(oldName, newName)) {
            return;
        }
        Scope current = scope.get();
        AccessPrincipal who = principalResolver.principalOf(current);
        AccessGrant.Kind.of(from.getClass()).ifPresent(kind -> keep(current, who, to, "renamed from " + oldName,
                ns -> ns.withGrantsRenamed(kind, oldName, newName)));
    }

    @Override
    public void onDeleted(AccessResource what) {
        Scope current = scope.get();
        AccessPrincipal who = principalResolver.principalOf(current);
        AccessGrant.Kind.of(what.getClass()).ifPresent(kind -> keep(current, who, what, "deleted, its grants with it",
                ns -> ns.withoutGrants(kind, AccessGrant.nameOf(what))));
    }

    @Override
    public void onChanged(AccessResource what, String change) {
        policy.changed(AccessChange.of(principalResolver.principalOf(scope.get()), what, change));
    }

    /** Saves {@code edit} of the grants where it changes any, and tells the policy. */
    private void keep(Scope current, AccessPrincipal who, AccessResource what, String change,
                      UnaryOperator<NamespaceDefinition> edit) {
        namespaceService.get().ifPresent(service -> service.findNamespace(current.namespace())
                .filter(namespace -> !edit.apply(namespace).grants().equals(namespace.grants()))
                .ifPresent(namespace -> {
                    service.changeAccess(current.namespace(), edit);
                    policy.changed(AccessChange.of(who, what, change));
                }));
    }
}

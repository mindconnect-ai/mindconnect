package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The {@link AccessManagement} of a scope's namespace: each call asks the installation's access guard, in
 * that scope, for {@code MANAGE} on the namespace; each change is saved through the namespace service and
 * told to the policy, which hands it to its listeners.
 */
final class RuntimeAccessManagement implements AccessManagement {

    private final PluginManagementRuntime runtime;
    private final Supplier<Scope> scope;

    RuntimeAccessManagement(PluginManagementRuntime runtime, Supplier<Scope> scope) {
        this.runtime = runtime;
        this.scope = scope;
    }

    @Override
    public Map<String, Set<Email>> getGroups() {
        Scope where = scope.get();
        manager(where);
        return namespace(where).groups();
    }

    @Override
    public void setGroupMembers(String group, Set<Email> members) {
        change(AccessResource.Namespace.of(scope.get().namespace().value()),
                "group " + group + " = " + new TreeSet<>(members.stream().map(Email::value).toList()),
                ns -> ns.withGroup(group, members));
    }

    @Override
    public void deleteGroup(String group) {
        change(AccessResource.Namespace.of(scope.get().namespace().value()), "group " + group + " deleted",
                ns -> ns.withoutGroup(group));
    }

    @Override
    public List<AccessGrant> getGrants(AccessResource what) {
        Scope where = scope.get();
        manager(where);
        AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
        return namespace(where).grantsOn(probe.kind(), probe.name());
    }

    @Override
    public void setGrants(AccessResource what, Set<String> grantees, AccessAction action) {
        AccessGrant grant = AccessGrant.on(what, grantees, action);
        change(what, action + " for " + new TreeSet<>(grant.grantees()), ns -> ns.withGrant(grant));
    }

    @Override
    public void clearGrants(AccessResource what) {
        AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
        change(what, "open to every member", ns -> ns.withoutGrants(probe.kind(), probe.name()));
    }

    private void change(AccessResource what, String change, UnaryOperator<NamespaceDefinition> edit) {
        Scope where = scope.get();
        AccessPrincipal who = manager(where);
        runtime.get(NamespaceService.class).changeAccess(where.namespace(), edit);
        runtime.get(AccessPolicy.class).changed(AccessChange.of(who, what, change));
    }

    /** @throws ai.mindconnect.agent.access.domain.AccessDeniedException unless the scope manages its namespace */
    private AccessPrincipal manager(Scope where) {
        runtime.require(where, AccessAction.MANAGE, AccessResource.Namespace.of(where.namespace().value()));
        // Who made the change, as the audit trail names them.
        return runtime.get(PrincipalResolver.class).principalOf(where);
    }

    private NamespaceDefinition namespace(Scope where) {
        return runtime.get(NamespaceService.class).findNamespace(where.namespace())
                .orElseThrow(() -> new IllegalArgumentException("No namespace '" + where.namespace().value() + "'"));
    }
}

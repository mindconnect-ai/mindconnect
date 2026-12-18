package ai.mindconnect.agent.management.builder;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * The {@link AccessManagement} of a scope's namespace: each call asks the installation's access guard, in
 * that scope, for {@code MANAGE} on the namespace; each change is saved through the namespace service — a
 * member's by its own rules, as the scope's user — and told to the policy, which hands it to its listeners.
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
    public Map<Email, NamespaceRole> getMembers() {
        Scope where = scope.get();
        manager(where);
        return members(namespace(where));
    }

    @Override
    public void setMember(Email member, NamespaceRole role) {
        Email address = namespaces().address(member.value());
        member(address + " = " + role, (namespaceService, where, actor) -> {
            NamespaceRole now = members(namespaceService.findNamespace(where).orElseThrow()).get(address);
            if (now == null) {
                namespaceService.invite(where, actor, address, role);
            } else if (now != role) {
                if (role == NamespaceRole.ADMIN) {
                    namespaceService.promote(where, actor, address);
                } else {
                    namespaceService.demote(where, actor, address);
                }
            }
        });
    }

    @Override
    public void deleteMember(Email member) {
        Email address = namespaces().address(member.value());
        member(address + " removed", (namespaceService, where, actor) -> {
            if (members(namespaceService.findNamespace(where).orElseThrow()).containsKey(address)) {
                namespaceService.removeMember(where, actor, address);
            }
        });
    }

    /** A change of the members, made by the scope's user as the namespace service has it, then told the policy. */
    private void member(String change, MemberChange edit) {
        Scope where = scope.get();
        AccessPrincipal who = manager(where);
        if (where.user() == null) {
            throw new IllegalArgumentException("The members of a namespace are changed by one of its admins");
        }
        edit.apply(namespaces(), where.namespace(), where.user());
        runtime.get(AccessPolicy.class).changed(AccessChange.of(who,
                AccessResource.Namespace.of(where.namespace().value()), "member " + change));
    }

    private static Map<Email, NamespaceRole> members(NamespaceDefinition namespace) {
        Map<Email, NamespaceRole> members = new LinkedHashMap<>();
        namespace.admins().forEach(admin -> members.put(admin, NamespaceRole.ADMIN));
        namespace.users().forEach(user -> members.putIfAbsent(user, NamespaceRole.USER));
        return members;
    }

    @FunctionalInterface
    private interface MemberChange {
        void apply(NamespaceService namespaceService, Namespace where, UserId actor);
    }

    @Override
    public void setGroupMembers(String group, Set<Email> members) {
        Set<Email> addresses = new LinkedHashSet<>();
        members.forEach(member -> addresses.add(namespaces().address(member.value())));
        change(AccessResource.Namespace.of(scope.get().namespace().value()),
                "group " + group + " = " + new TreeSet<>(addresses.stream().map(Email::value).toList()),
                ns -> ns.withGroup(group, addresses));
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
        if (action != null && action != AccessAction.USE) {
            throw new IllegalArgumentException("A grant gives USE, which reading comes with; " + action
                    + " is the namespace's managers' alone");
        }
        Namespace where = scope.get().namespace();
        if (where.equals(namespaces().defaultNamespace()) && namespaces().defaultIsOpen()) {
            throw new IllegalArgumentException("The default namespace '" + where.value() + "' is open: everyone "
                    + "manages it, so a grant would restrict nobody");
        }
        AccessGrant grant = AccessGrant.on(what, addressed(grantees), AccessAction.USE);
        change(what, AccessAction.USE + " for " + new TreeSet<>(grant.grantees()), ns -> ns.withGrant(grant));
    }

    @Override
    public void clearGrants(AccessResource what) {
        AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
        change(what, "open to every member", ns -> ns.withoutGrants(probe.kind(), probe.name()));
    }

    /** {@code grantees} with every {@code user:} entry an address, a bare name qualified as invitations do. */
    private Set<String> addressed(Set<String> grantees) {
        Set<String> entries = new LinkedHashSet<>();
        for (String entry : grantees == null ? Set.<String>of() : grantees) {
            String value = entry == null ? "" : entry.strip();
            entries.add(value.startsWith(AccessGrant.USER) && value.length() > AccessGrant.USER.length()
                    ? AccessGrant.user(namespaces().address(value.substring(AccessGrant.USER.length())))
                    : value);
        }
        return entries;
    }

    private NamespaceService namespaces() {
        return runtime.get(NamespaceService.class);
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
                .orElseThrow(() -> NotFoundException.of("Namespace", where.namespace().value()));
    }
}

package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.admin.namespace.NamespaceMemberService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The runtime's access management as the admin UI's tests need it, over a namespace service: a namespace's
 * admins manage it, anybody else is refused as the access policy refuses them.
 */
public final class TestAccess {

    private TestAccess() {
    }

    /** A runtime whose access management works in the scope {@code scope} supplies at each call. */
    public static ManagementRuntime scoped(NamespaceService namespaces, Supplier<Scope> scope) {
        AccessManagement access = new Management(namespaces, scope);
        return (ManagementRuntime) Proxy.newProxyInstance(TestAccess.class.getClassLoader(),
                new Class<?>[]{ManagementRuntime.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "accessManagement" -> access;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** A runtime whose {@code in(scope)} is the access management of that scope. */
    public static LocalManagementRuntime runtime(NamespaceService namespaces) {
        return runtime(namespaces, null);
    }

    /**
     * A runtime with these namespaces and users, working in the system scope of the default namespace, whose
     * {@code in(scope)} is the access management of that scope.
     */
    public static LocalManagementRuntime runtime(NamespaceService namespaces, UserService users) {
        return (LocalManagementRuntime) Proxy.newProxyInstance(TestAccess.class.getClassLoader(),
                new Class<?>[]{LocalManagementRuntime.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "in" -> scoped(namespaces, () -> (Scope) args[0]);
                    case "namespaceService" -> namespaces;
                    case "userService" -> users;
                    case "scopeSupplier" -> ScopeSupplier.local();
                    case "scope" -> ScopeSupplier.local().get();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** Namespace members over {@link #runtime(NamespaceService, UserService)}, with a seeding that seeds nothing. */
    public static NamespaceMemberService members(NamespaceService namespaces, UserService users) {
        LocalManagementRuntime runtime = runtime(namespaces, users);
        return new NamespaceMemberService(runtime, new NamespaceSeeding(null, runtime));
    }

    /** The definition access the forms use, in the namespace and for the user of {@code scope}. */
    public static DefinitionAccess definitionAccess(NamespaceService namespaces, ScopeSupplier scope) {
        return new DefinitionAccess(scoped(namespaces, scope::get).accessManagement(), namespaces, scope);
    }

    /** Definition access for a caller who manages nothing: the forms carry no access fields. */
    public static DefinitionAccess none() {
        return definitionAccess(new ai.mindconnect.namespace.service.DefaultNamespaceService(
                new ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository(),
                ai.mindconnect.agent.scope.Namespace.DEFAULT), ScopeSupplier.local());
    }

    private record Management(NamespaceService namespaces, Supplier<Scope> scope) implements AccessManagement {

        @Override
        public Map<Email, NamespaceRole> getMembers() {
            NamespaceDefinition ns = namespace();
            Map<Email, NamespaceRole> members = new java.util.LinkedHashMap<>();
            ns.admins().forEach(admin -> members.put(admin, NamespaceRole.ADMIN));
            ns.users().forEach(user -> members.putIfAbsent(user, NamespaceRole.USER));
            return members;
        }

        @Override
        public void setMember(Email member, NamespaceRole role) {
            Email address = namespaces.address(member.value());
            NamespaceRole now = getMembers().get(address);
            Scope where = scope.get();
            if (now == null) {
                namespaces.invite(where.namespace(), where.user(), address, role);
            } else if (now != role) {
                if (role == NamespaceRole.ADMIN) {
                    namespaces.promote(where.namespace(), where.user(), address);
                } else {
                    namespaces.demote(where.namespace(), where.user(), address);
                }
            }
        }

        @Override
        public void deleteMember(Email member) {
            Email address = namespaces.address(member.value());
            if (getMembers().containsKey(address)) {
                namespaces.removeMember(scope.get().namespace(), scope.get().user(), address);
            }
        }

        @Override
        public Map<String, Set<Email>> getGroups() {
            return namespace().groups();
        }

        @Override
        public void setGroupMembers(String group, Set<Email> members) {
            change(ns -> ns.withGroup(group, members));
        }

        @Override
        public void deleteGroup(String group) {
            change(ns -> ns.withoutGroup(group));
        }

        @Override
        public List<AccessGrant> getGrants(AccessResource what) {
            AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
            return namespace().grantsOn(probe.kind(), probe.name());
        }

        @Override
        public void setGrants(AccessResource what, Set<String> grantees, AccessAction action) {
            AccessGrant grant = AccessGrant.on(what, grantees, action);
            change(ns -> ns.withGrant(grant));
        }

        @Override
        public void clearGrants(AccessResource what) {
            AccessGrant probe = AccessGrant.on(what, Set.of(), AccessAction.USE);
            change(ns -> ns.withoutGrants(probe.kind(), probe.name()));
        }

        private void change(UnaryOperator<NamespaceDefinition> edit) {
            namespace();
            namespaces.changeAccess(scope.get().namespace(), edit);
        }

        private NamespaceDefinition namespace() {
            Scope where = scope.get();
            AccessResource.Namespace resource = AccessResource.Namespace.of(where.namespace().value());
            if (where.user() == null || !namespaces.isAdmin(where.user(), where.namespace())) {
                throw new AccessDeniedException(AccessPrincipal.of(where), AccessAction.MANAGE, resource);
            }
            return namespaces.findNamespace(where.namespace()).orElseThrow();
        }
    }
}

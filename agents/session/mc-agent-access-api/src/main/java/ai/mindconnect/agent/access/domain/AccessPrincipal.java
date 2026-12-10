package ai.mindconnect.agent.access.domain;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/**
 * Who asks: a user, or nobody — the system itself, as a job, a migration or the command line in
 * {@link Scope#local()} works — in the namespace the call works in, with the groups the installation's
 * group providers put them in there.
 *
 * @param user      the user behind the call; {@code null} for the system
 * @param namespace where the call works
 * @param groups    what the user is in this namespace, such as {@value #NAMESPACE_MANAGER}
 */
public record AccessPrincipal(UserId user, Namespace namespace, Set<String> groups) {

    /** Who shapes a namespace's configuration: its agents, tools, stores, skills, MCP servers, itself. */
    public static final String NAMESPACE_MANAGER = "namespace-manager";

    /** Who oversees the other users' data in a namespace: reads and deletes their sessions. */
    public static final String NAMESPACE_OVERSEER = "namespace-overseer";

    /** The group of the installation's admins: manager and overseer everywhere, and what runs on the host. */
    public static final String INSTALLATION_ADMIN = "installation-admin";

    /** Who may create namespaces of their own, and so become their admin; the installation's admins may too. */
    public static final String NAMESPACE_CREATOR = "namespace-creator";

    public AccessPrincipal {
        if (namespace == null) throw new IllegalArgumentException("namespace must not be null");
        groups = groups == null ? Set.of() : Set.copyOf(groups);
    }

    /** The scope's user in its namespace, in no group. */
    public static AccessPrincipal of(Scope scope) {
        return new AccessPrincipal(scope.user(), scope.namespace(), Set.of());
    }

    /** The scope's user in its namespace, in {@code groups}. */
    public static AccessPrincipal of(Scope scope, Set<String> groups) {
        return new AccessPrincipal(scope.user(), scope.namespace(), groups);
    }

    public AccessPrincipal withGroups(Set<String> groups) {
        return new AccessPrincipal(user, namespace, groups);
    }

    /** This principal in {@code group} as well. */
    public AccessPrincipal withGroup(String group) {
        Set<String> more = new HashSet<>(groups);
        more.add(group);
        return new AccessPrincipal(user, namespace, more);
    }

    public Optional<UserId> userIfAny() {
        return Optional.ofNullable(user);
    }

    /** Whether nobody is behind the call: the system. */
    public boolean isSystem() {
        return user == null;
    }

    /** Whether the principal is {@code other}; the system is nobody, so never. */
    public boolean is(UserId other) {
        return user != null && user.equals(other);
    }

    public boolean inGroup(String group) {
        return groups.contains(group);
    }

    /** Whether the principal shapes the namespace's configuration: its manager, or the installation's admin. */
    public boolean managesNamespace() {
        return inGroup(NAMESPACE_MANAGER) || inGroup(INSTALLATION_ADMIN);
    }

    /** Whether the principal oversees the other users' data: the namespace's overseer, or the installation's admin. */
    public boolean overseesNamespace() {
        return inGroup(NAMESPACE_OVERSEER) || inGroup(INSTALLATION_ADMIN);
    }

    @Override
    public String toString() {
        return (user == null ? "the system" : user.value()) + " in " + namespace.value()
                + (groups.isEmpty() ? "" : " " + new TreeSet<>(groups));
    }
}

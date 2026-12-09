package ai.mindconnect.agent.access.domain;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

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
 * @param groups    what the user is in this namespace, such as {@value #NAMESPACE_ADMIN}
 */
public record Principal(UserId user, Namespace namespace, Set<String> groups) {

    /** The group of a namespace's admins: who shapes it. */
    public static final String NAMESPACE_ADMIN = "admin";

    /** The group of the installation's admins: everything a namespace admin may, and what runs on the host. */
    public static final String INSTALLATION_ADMIN = "installation-admin";

    public Principal {
        if (namespace == null) throw new IllegalArgumentException("namespace must not be null");
        groups = groups == null ? Set.of() : Set.copyOf(groups);
    }

    /** The scope's user in its namespace, in no group. */
    public static Principal of(Scope scope) {
        return new Principal(scope.user(), scope.namespace(), Set.of());
    }

    /** The scope's user in its namespace, in {@code groups}. */
    public static Principal of(Scope scope, Set<String> groups) {
        return new Principal(scope.user(), scope.namespace(), groups);
    }

    public Principal withGroups(Set<String> groups) {
        return new Principal(user, namespace, groups);
    }

    /** This principal in {@code group} as well. */
    public Principal withGroup(String group) {
        Set<String> more = new HashSet<>(groups);
        more.add(group);
        return new Principal(user, namespace, more);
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

    /** Whether the principal shapes the namespace: its admin, or the installation's. */
    public boolean isAdmin() {
        return inGroup(NAMESPACE_ADMIN) || inGroup(INSTALLATION_ADMIN);
    }

    @Override
    public String toString() {
        return (user == null ? "the system" : user.value()) + " in " + namespace.value()
                + (groups.isEmpty() ? "" : " " + groups);
    }
}

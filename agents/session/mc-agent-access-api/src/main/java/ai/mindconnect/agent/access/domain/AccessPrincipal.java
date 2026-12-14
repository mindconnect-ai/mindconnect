package ai.mindconnect.agent.access.domain;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/**
 * Who asks: a user; the system itself, as a job, a migration or the command line in {@link Scope#local()} works,
 * which its scope marks {@linkplain Scope#isSystem() as the system}; or nobody, neither, as an anonymous request —
 * in the namespace the call works in, with the groups the installation's group providers put them in there.
 */
public final class AccessPrincipal {

    /** Who shapes a namespace's configuration: its agents, tools, stores, skills, MCP servers, itself. */
    public static final String NAMESPACE_MANAGER = "namespace-manager";

    /** Who oversees the other users' data in a namespace: reads and deletes their sessions. */
    public static final String NAMESPACE_OVERSEER = "namespace-overseer";

    /** The group of the installation's admins: manager and overseer everywhere, and what runs on the host. */
    public static final String INSTALLATION_ADMIN = "installation-admin";

    /** Who may create namespaces of their own, and so become their admin; the installation's admins may too. */
    public static final String NAMESPACE_CREATOR = "namespace-creator";

    private final UserId user;
    private final Namespace namespace;
    private final Set<String> groups;
    private final boolean system;

    /**
     * @param user      the user behind the call; {@code null} for nobody
     * @param namespace where the call works
     * @param groups    what the user is in this namespace, such as {@value #NAMESPACE_MANAGER}
     */
    public static AccessPrincipal of(UserId user, Namespace namespace, Set<String> groups) {
        return new AccessPrincipal(user, namespace, groups, false);
    }

    private AccessPrincipal(UserId user, Namespace namespace, Set<String> groups, boolean system) {
        if (namespace == null) throw new IllegalArgumentException("namespace must not be null");
        this.user = user;
        this.namespace = namespace;
        this.groups = groups == null ? Set.of() : Set.copyOf(groups);
        this.system = system;
    }

    /** Who the scope stands for in its namespace, in no group. */
    public static AccessPrincipal of(Scope scope) {
        return of(scope, Set.of());
    }

    /** Who the scope stands for in its namespace, in {@code groups}. */
    public static AccessPrincipal of(Scope scope, Set<String> groups) {
        return new AccessPrincipal(scope.user(), scope.namespace(), groups, scope.isSystem());
    }

    public UserId user() {
        return user;
    }

    public Namespace namespace() {
        return namespace;
    }

    public Set<String> groups() {
        return groups;
    }

    public AccessPrincipal withGroups(Set<String> groups) {
        return new AccessPrincipal(user, namespace, groups, system);
    }

    /** This principal in {@code group} as well. */
    public AccessPrincipal withGroup(String group) {
        Set<String> more = new HashSet<>(groups);
        more.add(group);
        return new AccessPrincipal(user, namespace, more, system);
    }

    public Optional<UserId> userIfAny() {
        return Optional.ofNullable(user);
    }

    /** Whether the system acts, as its scope said on purpose. */
    public boolean isSystem() {
        return system;
    }

    /** Whether nobody acts: no user, and not the system. */
    public boolean isNobody() {
        return user == null && !system;
    }

    /** Whether the principal is {@code other}; the system and nobody never are. */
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
    public boolean equals(Object other) {
        return other instanceof AccessPrincipal principal && system == principal.system
                && Objects.equals(user, principal.user) && namespace.equals(principal.namespace)
                && groups.equals(principal.groups);
    }

    @Override
    public int hashCode() {
        return Objects.hash(user, namespace, groups, system);
    }

    @Override
    public String toString() {
        return (system ? "the system" : user == null ? "nobody" : user.value()) + " in " + namespace.value()
                + (groups.isEmpty() ? "" : " " + new TreeSet<>(groups));
    }
}

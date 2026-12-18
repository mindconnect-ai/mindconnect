package ai.mindconnect.agent.access.domain;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;

/**
 * The groups the verified token of a request's caller puts them in, carried in the {@link Scope} under
 * {@value #KEY}: so that they travel with the scope into the work the request starts — a turn on a worker
 * thread, where no request is — and count there as at the request. Each is the access group
 * {@value #PREFIX}{@code <name>}, as a namespace's own groups are.
 *
 * <p>Only the server sets the attribute, from the token it verified, when it binds a request's scope; nothing
 * a client sends may become it. It belongs to the scope's user: a scope for another user leaves it behind
 * ({@link #forUser}).
 */
public final class TokenGroupAttribute {

    /** The scope attribute the token's groups travel in, comma-separated. */
    public static final String KEY = "access.groups";

    /** What a group of the token is named with as an access group. */
    public static final String PREFIX = "group:";

    private TokenGroupAttribute() {
    }

    /**
     * {@code scope} with the token's group {@code names} — a name with a comma, which the attribute cannot
     * keep apart, and a blank one left out; {@code scope} without the attribute where none is left.
     */
    public static Scope carry(Scope scope, Collection<String> names) {
        String carried = names.stream().filter(Objects::nonNull).map(String::strip)
                .filter(name -> !name.isEmpty() && name.indexOf(',') < 0).distinct()
                .collect(Collectors.joining(","));
        Scope without = without(scope);
        return carried.isEmpty() ? without : without.withAttribute(KEY, carried);
    }

    /** The access groups the scope carries for its user; none for the system. */
    public static Set<String> groupsOf(Scope scope) {
        if (scope.userIfAny().isEmpty()) {
            return Set.of();
        }
        return namesOf(scope).stream().map(name -> PREFIX + name).collect(Collectors.toUnmodifiableSet());
    }

    /** The token's group names the scope carries, as the token named them. */
    public static List<String> namesOf(Scope scope) {
        return scope.attribute(KEY).stream().flatMap(carried -> Arrays.stream(carried.split(",")))
                .filter(name -> !name.isBlank()).toList();
    }

    /**
     * The scope for {@code user} in the namespace of {@code scope}: {@code scope} itself where it is the same user
     * (the system's stays the system's), else {@code user}'s without the token groups.
     */
    public static Scope forUser(Scope scope, UserId user) {
        return Objects.equals(scope.user(), user) ? scope : without(scope.withUser(user));
    }

    /** {@code scope} without the token's groups. */
    public static Scope without(Scope scope) {
        if (scope.attribute(KEY).isEmpty()) {
            return scope;
        }
        Map<String, String> kept = new LinkedHashMap<>(scope.attributes());
        kept.remove(KEY);
        return scope.withAttributes(kept);
    }
}

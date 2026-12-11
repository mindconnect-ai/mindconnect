package ai.mindconnect.agent.access.domain;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;

/**
 * The groups the verified token of a request's caller puts them in, carried in the {@link Scope} under
 * {@value #KEY} together with the token's expiry under {@value #EXPIRES}: so that they travel with the scope
 * into the work the request starts — a turn on a worker thread, where no request is — and count there as at
 * the request, until the token expires. Each is the access group {@value #PREFIX}{@code <name>}, as a
 * namespace's own groups are.
 *
 * <p>Only the server sets the attribute, from the token it verified, when it binds a request's scope; nothing
 * a client sends may become it. It belongs to the scope's user: a scope for another user leaves it behind
 * ({@link #forUser}). Groups without a known expiry, or past it, count for nobody.
 */
public final class TokenGroupAttribute {

    /** The scope attribute the token's groups travel in, comma-separated. */
    public static final String KEY = "access.groups";

    /** The scope attribute of the instant the token expires, ISO-8601; the groups count until then. */
    public static final String EXPIRES = "access.groups.expires";

    /** What a group of the token is named with as an access group. */
    public static final String PREFIX = "group:";

    private TokenGroupAttribute() {
    }

    /**
     * {@code scope} with the token's group {@code names} until {@code expiresAt} — a name with a comma, which the
     * attribute cannot keep apart, and a blank one left out; {@code scope} without the attribute where none is
     * left, where the expiry is not known ({@code null}) or where it has passed.
     */
    public static Scope carry(Scope scope, Collection<String> names, Instant expiresAt) {
        String carried = names.stream().filter(Objects::nonNull).map(String::strip)
                .filter(name -> !name.isEmpty() && name.indexOf(',') < 0).distinct()
                .collect(Collectors.joining(","));
        Scope without = without(scope);
        if (carried.isEmpty() || expiresAt == null || !expiresAt.isAfter(Instant.now())) {
            return without;
        }
        return without.withAttribute(KEY, carried).withAttribute(EXPIRES, expiresAt.toString());
    }

    /** The access groups the scope carries for its user; none for the system and none once the token expired. */
    public static Set<String> groupsOf(Scope scope) {
        if (scope.userIfAny().isEmpty()) {
            return Set.of();
        }
        return namesOf(scope).stream().map(name -> PREFIX + name).collect(Collectors.toUnmodifiableSet());
    }

    /** The token's group names the scope carries, as the token named them; none once the token expired. */
    public static List<String> namesOf(Scope scope) {
        if (expiryOf(scope).filter(expiry -> expiry.isAfter(Instant.now())).isEmpty()) {
            return List.of();
        }
        return scope.attribute(KEY).stream().flatMap(carried -> Arrays.stream(carried.split(",")))
                .filter(name -> !name.isBlank()).toList();
    }

    /** When the token the scope's groups come from expires; empty where it carries none or the instant is unreadable. */
    public static Optional<Instant> expiryOf(Scope scope) {
        try {
            return scope.attribute(EXPIRES).map(Instant::parse);
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** The scope for {@code user} in the namespace of {@code scope}: its token groups only where it is the same user. */
    public static Scope forUser(Scope scope, UserId user) {
        Scope other = new Scope(scope.namespace(), user, scope.attributes());
        return Objects.equals(scope.user(), user) ? other : without(other);
    }

    /** {@code scope} without the token's groups and their expiry. */
    public static Scope without(Scope scope) {
        if (scope.attribute(KEY).isEmpty() && scope.attribute(EXPIRES).isEmpty()) {
            return scope;
        }
        Map<String, String> kept = new LinkedHashMap<>(scope.attributes());
        kept.remove(KEY);
        kept.remove(EXPIRES);
        return new Scope(scope.namespace(), scope.user(), kept);
    }
}

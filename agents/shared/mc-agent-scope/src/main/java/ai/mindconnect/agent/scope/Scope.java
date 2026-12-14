package ai.mindconnect.agent.scope;

import ai.mindconnect.agent.UserId;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Who is working where: the context a unit of work runs in.
 *
 * <p>The {@link #namespace()} is the storage partition every adapter call
 * goes to — the one part the runtime itself depends on. Who acts is one of three:
 * a {@link #user()} (a request, a chat turn); the {@linkplain #isSystem() system}
 * (a start-up routine, a migration, a sweep, a library working for itself), which
 * says so with {@link #system(Namespace)}; or nobody — no user and not the system,
 * as an anonymous request — who is let do nothing where access is checked.
 * The {@link #attributes()} are the host's — a selected group, an organisation,
 * a role — carried along for hosts that scope more finely than the
 * namespace, and ignored by the runtime.
 *
 * <p>A scope is a value: build a new one to change it.
 */
public final class Scope {

    private final Namespace namespace;
    private final UserId user;
    private final Map<String, String> attributes;
    private final boolean system;

    /** Work in {@code namespace} on {@code user}'s behalf, or nobody's where {@code user} is null — never the system's. */
    public static Scope of(Namespace namespace, UserId user, Map<String, String> attributes) {
        return new Scope(namespace, user, attributes, false);
    }

    private Scope(Namespace namespace, UserId user, Map<String, String> attributes, boolean system) {
        if (namespace == null) throw new IllegalArgumentException("namespace must not be null");
        if (system && user != null) throw new IllegalArgumentException("the system acts for no user");
        this.namespace = namespace;
        this.user = user;
        this.attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        this.system = system;
    }

    /** The system working in {@code namespace}: internal work that may see and change everything there. */
    public static Scope system(Namespace namespace) {
        return new Scope(namespace, null, Map.of(), true);
    }

    /** Work in {@code namespace} on nobody's behalf: not the system, so let do nothing where access is checked. */
    public static Scope of(Namespace namespace) {
        return of(namespace, null, Map.of());
    }

    /** Work in {@code namespace} on behalf of {@code user}; nobody's where {@code user} is null. */
    public static Scope of(Namespace namespace, UserId user) {
        return of(namespace, user, Map.of());
    }

    /**
     * The home scope of a single-user installation and what a library gets without asking: the system in
     * {@link Namespace#DEFAULT}.
     */
    public static Scope local() {
        return system(Namespace.DEFAULT);
    }

    public Namespace namespace() {
        return namespace;
    }

    /** The user behind the work; null for the system and for nobody. */
    public UserId user() {
        return user;
    }

    public Map<String, String> attributes() {
        return attributes;
    }

    /** Whether the system acts: said so on purpose with {@link #system(Namespace)}, never by a missing user. */
    public boolean isSystem() {
        return system;
    }

    /** The user behind the work, if any. */
    public Optional<UserId> userIfAny() {
        return Optional.ofNullable(user);
    }

    /** This scope on {@code user}'s behalf: no longer the system's, and nobody's where {@code user} is null. */
    public Scope withUser(UserId user) {
        return new Scope(namespace, user, attributes, false);
    }

    public Scope withNamespace(Namespace namespace) {
        return new Scope(namespace, user, attributes, system);
    }

    /** This scope plus one host attribute; an existing value for {@code key} is replaced. */
    public Scope withAttribute(String key, String value) {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("attribute key must not be blank");
        if (value == null) throw new IllegalArgumentException("attribute value must not be null");
        var copy = new java.util.LinkedHashMap<>(attributes);
        copy.put(key, value);
        return new Scope(namespace, user, copy, system);
    }

    /** This scope with {@code attributes} in place of its own; who acts stays. */
    public Scope withAttributes(Map<String, String> attributes) {
        return new Scope(namespace, user, attributes, system);
    }

    public Optional<String> attribute(String key) {
        return Optional.ofNullable(attributes.get(key));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Scope scope && system == scope.system && namespace.equals(scope.namespace)
                && Objects.equals(user, scope.user) && attributes.equals(scope.attributes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(namespace, user, attributes, system);
    }

    @Override
    public String toString() {
        return namespace.value() + (user == null ? "" : "/" + user.value()) + (system ? " (system)" : "")
                + (attributes.isEmpty() ? "" : attributes.toString());
    }
}

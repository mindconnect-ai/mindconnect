package ai.mindconnect.namespace.domain;

import ai.mindconnect.agent.scope.Namespace;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A namespace as the installation knows it: the partition everything else
 * lives in, and who may work there in which role.
 *
 * <p>The id is the {@link Namespace} every adapter is bound to — the
 * directory name on disk, the partition column in Postgres. Membership is the
 * n:m side of "a user can work in several namespaces": the record lists its
 * people, and a user's namespaces are the records that list them.
 *
 * <p><strong>People are listed by e-mail</strong>, in one of two lists.
 * {@link #admins()} shape the namespace, {@link #users()} work in it — see
 * {@link NamespaceRole}. An e-mail exists before an account does, so a
 * namespace can be prepared for people who have never signed in; nothing has
 * to be pending, and nothing has to be sent. Addresses are lower-cased and
 * kept as {@link Email} values, so a list in JSON is plain addresses.
 *
 * <p>The creator is one entry among the admins, and the only one that cannot
 * be taken out: a namespace without an admin would be nobody's to clean up.
 * Deleting stays theirs alone — an admin they promoted shapes the namespace,
 * but does not get to throw away everyone's work.
 *
 * @param id          the namespace, as the stores know it
 * @param displayName what to show; null falls back to the id
 * @param createdBy   who created it, as an entry; null for the installation's default namespace
 * @param createdAt   when it was created
 * @param admins      who shapes it, the creator included; never null
 * @param users       who works in it; never null, and never anyone who is also an admin
 * @param environment the namespace's variables — an API key everyone working here shares, say —
 *                    which {@code ${VAR}} placeholders resolve from after the user's own and
 *                    before the process's; values are stored encrypted, {@code enc:} prefixed
 * @param brand       the brand this namespace belongs to, as that brand's own namespace id:
 *                    a brand's namespace carries its own id, a namespace created by somebody
 *                    working under that brand carries it too, and null means it belongs to no
 *                    brand. It is what decides where a namespace is offered at all — under the
 *                    addresses of its brand, and nowhere else
 */
public record NamespaceDefinition(
        Namespace id,
        String displayName,
        Email createdBy,
        Instant createdAt,
        Set<Email> admins,
        Set<Email> users,
        Map<String, String> environment,
        Namespace brand
) {
    public NamespaceDefinition {
        Objects.requireNonNull(id, "A namespace needs an id");
        Objects.requireNonNull(createdAt, "A namespace needs a creation time");
        Set<Email> shapers = entries(admins);
        if (createdBy != null) shapers.add(createdBy);
        Set<Email> workers = entries(users);
        workers.removeAll(shapers);
        admins = Set.copyOf(shapers);
        users = Set.copyOf(workers);
        environment = environment == null ? Map.of() : Map.copyOf(environment);
    }

    /**
     * A namespace whose admins are given — by configuration, or the one person who
     * created it. The <em>first</em> of them is its creator, so that deleting it has an
     * owner; that is why this takes a list and not a set.
     *
     * @param brand the brand it belongs to; a brand's own namespace carries its own id here
     */
    public static NamespaceDefinition create(Namespace id, String displayName, List<Email> admins, Instant now,
                                             Namespace brand) {
        List<Email> shapers = admins == null ? List.of() : admins.stream().filter(Objects::nonNull).toList();
        Email creator = shapers.stream().findFirst().orElse(null);
        return new NamespaceDefinition(id, displayName, creator, now, new LinkedHashSet<>(shapers), Set.of(),
                null, brand);
    }

    /** Whether this namespace belongs to {@code brand} — null being "no brand", which is a brand of its own kind. */
    public boolean belongsTo(Namespace brand) {
        return Objects.equals(this.brand, brand);
    }

    /** The name to show: the display name, else the id. */
    public String label() {
        return displayName != null && !displayName.isBlank() ? displayName : id.value();
    }

    /** What {@code who} may do here, or empty when this namespace does not list them. */
    public Optional<NamespaceRole> role(Actor who) {
        if (who == null) return Optional.empty();
        if (matches(admins, who)) return Optional.of(NamespaceRole.ADMIN);
        if (matches(users, who)) return Optional.of(NamespaceRole.USER);
        return Optional.empty();
    }

    public boolean isAdmin(Actor who) {
        return role(who).filter(NamespaceRole.ADMIN::equals).isPresent();
    }

    public boolean isMember(Actor who) {
        return role(who).isPresent();
    }

    /** Whether {@code who} created this namespace — the one right an admin cannot be given. */
    public boolean isCreator(Actor who) {
        return createdBy != null && who != null && who.matches(createdBy);
    }

    /** The address {@code who} is listed under here, or empty when they are not in it. */
    public Optional<Email> entryOf(Actor who) {
        Objects.requireNonNull(who, "who");
        for (Set<Email> list : List.of(admins, users)) {
            for (Email entry : list) {
                if (who.matches(entry)) return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /** This namespace with {@code entry} among its admins, taken out of the users if it was there. */
    public NamespaceDefinition withAdmin(Email entry) {
        Email value = require(entry);
        if (admins.contains(value)) return this;
        Set<Email> shapers = entries(admins);
        shapers.add(value);
        Set<Email> workers = entries(users);
        workers.remove(value);
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand);
    }

    /**
     * This namespace with {@code entry} among its users. An admin stays an admin —
     * {@link #demote} is how that is said, so that inviting somebody who already
     * shapes the namespace never quietly takes it away.
     */
    public NamespaceDefinition withUser(Email entry) {
        Email value = require(entry);
        if (admins.contains(value) || users.contains(value)) return this;
        Set<Email> workers = entries(users);
        workers.add(value);
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, workers, environment, brand);
    }

    /** This namespace with {@code entry} in the given role. */
    public NamespaceDefinition with(Email entry, NamespaceRole role) {
        return role == NamespaceRole.ADMIN ? withAdmin(entry) : withUser(entry);
    }

    /** This namespace with {@code entry} moved from the admins to the users; the creator stays. */
    public NamespaceDefinition demote(Email entry) {
        Email value = require(entry);
        if (!admins.contains(value)) return this;
        if (value.equals(createdBy)) {
            throw new IllegalArgumentException("The creator of '" + id.value() + "' stays an admin");
        }
        Set<Email> shapers = entries(admins);
        shapers.remove(value);
        Set<Email> workers = entries(users);
        workers.add(value);
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand);
    }

    /** This namespace without {@code entry} in either list; the creator cannot be removed. */
    public NamespaceDefinition without(Email entry) {
        Email value = entry;
        if (value == null || !(admins.contains(value) || users.contains(value))) return this;
        if (value.equals(createdBy)) {
            throw new IllegalArgumentException("The creator of '" + id.value() + "' cannot be removed");
        }
        Set<Email> shapers = entries(admins);
        shapers.remove(value);
        Set<Email> workers = entries(users);
        workers.remove(value);
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand);
    }

    public NamespaceDefinition withDisplayName(String displayName) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand);
    }

    /** This namespace with exactly {@code environment} as its variables ({@code null}: none). */
    public NamespaceDefinition withEnvironment(Map<String, String> environment) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand);
    }

    private static boolean matches(Set<Email> list, Actor who) {
        for (Email entry : list) {
            if (who.matches(entry)) return true;
        }
        return false;
    }

    /** A mutable, order-keeping copy without the nulls. */
    private static Set<Email> entries(Set<Email> raw) {
        Set<Email> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (Email entry : raw) {
            if (entry != null) out.add(entry);
        }
        return out;
    }

    private static Email require(Email entry) {
        if (entry == null) throw new IllegalArgumentException("An entry needs an e-mail address");
        return entry;
    }
}

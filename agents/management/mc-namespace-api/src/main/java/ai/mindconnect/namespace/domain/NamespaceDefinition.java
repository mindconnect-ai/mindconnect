package ai.mindconnect.namespace.domain;

import ai.mindconnect.agent.scope.Namespace;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A namespace as the installation knows it: the partition everything else
 * lives in, and who may work there in which role.
 *
 * <p>The record lists its people, and a user's namespaces are the records that
 * list them. People are listed by e-mail, because an e-mail exists before an
 * account does: a namespace can be prepared for people who have never signed in.
 *
 * <p>The creator is one entry among the admins, and the only one that cannot
 * be taken out: a namespace without an admin would be nobody's to clean up.
 *
 * @param displayName what to show; null falls back to the id
 * @param createdBy   who created it, as an entry; null for the installation's default namespace
 * @param admins      who shapes it, the creator included; never null
 * @param users       who works in it; never null, and never anyone who is also an admin
 * @param environment the namespace's variables — an API key everyone working here shares, say —
 *                    which {@code ${VAR}} placeholders resolve from after the user's own and
 *                    before the process's; values are stored encrypted, {@code enc:} prefixed
 * @param brand       the brand this namespace belongs to, as that brand's own namespace id; null
 *                    for none. A namespace is offered under the addresses of its brand only
 * @param groups      the namespace's groups by name, each with its members by e-mail; never null. The
 *                    access policy knows them as {@code group:<name>}
 * @param grants      which definitions are for whom ({@link AccessGrant}); never null. A definition no
 *                    grant covers is open to every member
 */
public record NamespaceDefinition(
        Namespace id,
        String displayName,
        Email createdBy,
        Instant createdAt,
        Set<Email> admins,
        Set<Email> users,
        Map<String, String> environment,
        Namespace brand,
        Map<String, Set<Email>> groups,
        List<AccessGrant> grants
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
        Map<String, Set<Email>> named = new LinkedHashMap<>();
        if (groups != null) groups.forEach((name, members) -> named.put(groupName(name), Set.copyOf(entries(members))));
        groups = Collections.unmodifiableMap(named);
        grants = grants == null ? List.of() : List.copyOf(grants);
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
                null, brand, Map.of(), List.of());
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
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand, groups, grants);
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
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, workers, environment, brand, groups, grants);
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
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand, groups, grants);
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
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, shapers, workers, environment, brand, groups, grants);
    }

    public NamespaceDefinition withDisplayName(String displayName) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand, groups, grants);
    }

    /** This namespace with exactly {@code environment} as its variables ({@code null}: none). */
    public NamespaceDefinition withEnvironment(Map<String, String> environment) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand, groups, grants);
    }

    public NamespaceDefinition withGroups(Map<String, Set<Email>> groups) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand, groups, grants);
    }

    public NamespaceDefinition withGrants(List<AccessGrant> grants) {
        return new NamespaceDefinition(id, displayName, createdBy, createdAt, admins, users, environment, brand, groups, grants);
    }

    /** This namespace with the group {@code name} of exactly {@code members}, made if it is new. */
    public NamespaceDefinition withGroup(String name, Set<Email> members) {
        Map<String, Set<Email>> named = new LinkedHashMap<>(groups);
        named.put(groupName(name), members == null ? Set.of() : members);
        return withGroups(named);
    }

    /** This namespace without the group {@code name}, which its grants then no longer name either. */
    public NamespaceDefinition withoutGroup(String name) {
        String group = groupName(name);
        if (!groups.containsKey(group)) return this;
        Map<String, Set<Email>> named = new LinkedHashMap<>(groups);
        named.remove(group);
        String entry = AccessGrant.group(group);
        List<AccessGrant> kept = grants.stream().map(grant -> grant.grantees().contains(entry)
                ? grant.withGrantees(grant.grantees().stream().filter(other -> !other.equals(entry)).collect(Collectors.toSet()))
                : grant).toList();
        return withGroups(named).withGrants(kept);
    }

    /** The groups {@code who} is a member of, by name. */
    public Set<String> groupsOf(Actor who) {
        Set<String> found = new LinkedHashSet<>();
        if (who == null) return found;
        groups.forEach((name, members) -> {
            if (matches(members, who)) found.add(name);
        });
        return found;
    }

    /**
     * This namespace with {@code grant} in place of the one for the same kind, name and action; a grant
     * that names nobody stays, and keeps the definition for the managers.
     */
    public NamespaceDefinition withGrant(AccessGrant grant) {
        Objects.requireNonNull(grant, "grant");
        List<AccessGrant> kept = new ArrayList<>(grants.stream().filter(other -> !sameTarget(other, grant)).toList());
        kept.add(grant);
        return withGrants(kept);
    }

    /** This namespace without the grants on the definition or pattern {@code name} of {@code kind}: open again. */
    public NamespaceDefinition withoutGrants(AccessGrant.Kind kind, String name) {
        String target = name == null ? "" : name.strip();
        return withGrants(grants.stream().filter(grant -> !(grant.kind() == kind && grant.name().equals(target))).toList());
    }

    /**
     * This namespace with the grants on the definition {@code from} of {@code kind} on {@code to}, its new
     * name, in place of any left there; grants on a pattern stay as they are.
     */
    public NamespaceDefinition withGrantsRenamed(AccessGrant.Kind kind, String from, String to) {
        List<AccessGrant> moved = grantsNamed(kind, from).stream().map(grant -> grant.withName(to)).toList();
        List<AccessGrant> kept = new ArrayList<>(withoutGrants(kind, from).withoutGrants(kind, to).grants());
        kept.addAll(moved);
        return withGrants(kept);
    }

    private List<AccessGrant> grantsNamed(AccessGrant.Kind kind, String name) {
        return grants.stream().filter(grant -> grant.kind() == kind && grant.name().equals(name)).toList();
    }

    /** The grants that cover the definition {@code name} of {@code kind}, by its name or a pattern. */
    public List<AccessGrant> grantsOn(AccessGrant.Kind kind, String name) {
        return grants.stream().filter(grant -> grant.covers(kind, name)).toList();
    }

    private static boolean sameTarget(AccessGrant one, AccessGrant other) {
        return one.kind() == other.kind() && one.name().equals(other.name()) && one.action() == other.action();
    }

    /** A group's name: letters and digits, with spaces, dots, dashes and underscores between them. */
    private static String groupName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (!name.matches("[\\p{L}\\p{N}]([\\p{L}\\p{N} ._-]*[\\p{L}\\p{N}])?")) {
            throw new IllegalArgumentException("'" + name + "' is no group name: use letters, digits, spaces, dots,"
                    + " dashes and underscores");
        }
        return name;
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

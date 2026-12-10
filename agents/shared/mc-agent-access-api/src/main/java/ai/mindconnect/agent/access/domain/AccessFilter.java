package ai.mindconnect.agent.access.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.UserId;

/**
 * Which of a kind of resource a principal may reach, said so that a store can ask for them in its own query
 * instead of loading the namespace and checking each: every one, none, those of some owners, some by their
 * key, or any of these. A filter may let through more than the policy allows — the check of each one
 * behind it decides — never less.
 *
 * <p>The key is what names the resource: a session's id, an agent's name.
 */
public sealed interface AccessFilter {

    /** Every one; {@code precise} false where a rule could not say which and the check of each decides. */
    record All(boolean precise) implements AccessFilter {
        @Override
        public boolean matches(UserId owner, String key) {
            return true;
        }
    }

    /** Not one. */
    record None() implements AccessFilter {
        @Override
        public boolean matches(UserId owner, String key) {
            return false;
        }
    }

    /** Those that belong to one of {@code owners}. */
    record OwnedBy(Set<UserId> owners) implements AccessFilter {
        public OwnedBy {
            owners = Set.copyOf(owners);
        }

        @Override
        public boolean matches(UserId owner, String key) {
            return owner != null && owners.contains(owner);
        }
    }

    /** Those of one of {@code keys}. */
    record Keys(Set<String> keys) implements AccessFilter {
        public Keys {
            keys = Set.copyOf(keys);
        }

        @Override
        public boolean matches(UserId owner, String key) {
            return key != null && keys.contains(key);
        }
    }

    /** Those any of {@code filters} lets through. */
    record AnyOf(List<AccessFilter> filters) implements AccessFilter {
        public AnyOf {
            filters = List.copyOf(filters);
        }

        @Override
        public boolean matches(UserId owner, String key) {
            return filters.stream().anyMatch(filter -> filter.matches(owner, key));
        }
    }

    /**
     * What {@code filter} lets through but those whose key one of {@code patterns} names: a key, or a
     * pattern where {@code *} stands for any run of characters, such as {@code bank_*}.
     */
    record Except(AccessFilter filter, Set<String> patterns) implements AccessFilter {
        public Except {
            patterns = Set.copyOf(patterns);
        }

        @Override
        public boolean matches(UserId owner, String key) {
            return filter.matches(owner, key) && (key == null || patterns.stream().noneMatch(p -> named(p, key)));
        }

        /** Whether {@code pattern} names {@code key}. */
        public static boolean named(String pattern, String key) {
            if (pattern.indexOf('*') < 0) {
                return pattern.equals(key);
            }
            StringBuilder regex = new StringBuilder();
            for (String part : pattern.split("\\*", -1)) {
                if (!regex.isEmpty()) regex.append(".*");
                regex.append(java.util.regex.Pattern.quote(part));
            }
            return key.matches(regex.toString());
        }
    }

    /** Whether the resource of {@code owner} ({@code null} for none) and {@code key} gets through. */
    boolean matches(UserId owner, String key);

    /** Whether it lets through every one. */
    default boolean isAll() {
        return this instanceof All;
    }

    static AccessFilter all() {
        return new All(true);
    }

    /** Every one, because a rule could not say which: the check of each decides. */
    static AccessFilter allImprecise() {
        return new All(false);
    }

    static AccessFilter none() {
        return new None();
    }

    static AccessFilter ownedBy(Set<UserId> owners) {
        return owners.isEmpty() ? none() : new OwnedBy(owners);
    }

    static AccessFilter ownedBy(UserId owner) {
        return ownedBy(Set.of(owner));
    }

    static AccessFilter keys(Set<String> keys) {
        return keys.isEmpty() ? none() : new Keys(keys);
    }

    /** What {@code filter} lets through but the keys {@code patterns} name; {@code filter} itself where there are none. */
    static AccessFilter except(AccessFilter filter, Set<String> patterns) {
        return patterns.isEmpty() || filter instanceof None ? filter : new Except(filter, patterns);
    }

    /**
     * What any of {@code filters} lets through, as simple as it gets: every one where one of them is — precise
     * where one of those is —, nothing of {@link None}, the owners and the keys each gathered into one.
     */
    static AccessFilter anyOf(List<AccessFilter> filters) {
        Set<UserId> owners = new LinkedHashSet<>();
        Set<String> keys = new LinkedHashSet<>();
        List<AccessFilter> others = new ArrayList<>();
        AccessFilter all = null;
        for (AccessFilter filter : flat(filters)) {
            switch (filter) {
                case All every when every.precise() -> {
                    return every;
                }
                case All every -> all = every;
                case OwnedBy ownedBy -> owners.addAll(ownedBy.owners());
                case Keys some -> keys.addAll(some.keys());
                case None ignored -> { }
                case Except except -> others.add(except);
                case AnyOf ignored -> throw new IllegalStateException("flattened");
            }
        }
        if (all != null) {
            return all;
        }
        List<AccessFilter> left = new ArrayList<>();
        if (!owners.isEmpty()) left.add(new OwnedBy(owners));
        if (!keys.isEmpty()) left.add(new Keys(keys));
        left.addAll(others);
        return switch (left.size()) {
            case 0 -> none();
            case 1 -> left.getFirst();
            default -> new AnyOf(left);
        };
    }

    private static List<AccessFilter> flat(List<AccessFilter> filters) {
        List<AccessFilter> flat = new ArrayList<>();
        for (AccessFilter filter : filters) {
            if (filter instanceof AnyOf any) flat.addAll(flat(any.filters()));
            else flat.add(filter);
        }
        return flat;
    }
}

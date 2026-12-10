package ai.mindconnect.agent.access.pg;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.access.domain.AccessFilter;

/**
 * An {@link AccessFilter} as a condition of a SQL query, for a store on Postgres: the owners as
 * {@code owner = ANY(?)}, the keys as {@code key = ANY(?)}, each with a {@code String[]} parameter; keys left
 * out by pattern as {@code NOT (key LIKE ANY(?))}, {@code *} standing for {@code %}.
 *
 * @param condition  to stand after {@code AND}, in parentheses where it has more than one part
 * @param parameters for the condition's placeholders, in their order
 */
public record AccessFilterSql(String condition, List<Object> parameters) {

    public AccessFilterSql {
        parameters = List.copyOf(parameters);
    }

    /** {@code filter} on a table whose owner and key stand in {@code ownerColumn} and {@code keyColumn}. */
    public static AccessFilterSql of(AccessFilter filter, String ownerColumn, String keyColumn) {
        return switch (filter) {
            case AccessFilter.All ignored -> new AccessFilterSql("TRUE", List.of());
            case AccessFilter.None ignored -> new AccessFilterSql("FALSE", List.of());
            case AccessFilter.OwnedBy ownedBy -> anyIn(ownerColumn,
                    ownedBy.owners().stream().map(owner -> owner.value()).sorted().toArray(String[]::new));
            case AccessFilter.Keys keys -> anyIn(keyColumn, keys.keys().stream().sorted().toArray(String[]::new));
            case AccessFilter.AnyOf any -> anyOf(any, ownerColumn, keyColumn);
            case AccessFilter.Except except -> except(except, ownerColumn, keyColumn);
        };
    }

    private static AccessFilterSql except(AccessFilter.Except except, String ownerColumn, String keyColumn) {
        AccessFilterSql kept = of(except.filter(), ownerColumn, keyColumn);
        String[] likes = except.patterns().stream().map(AccessFilterSql::like).sorted().toArray(String[]::new);
        List<Object> parameters = new ArrayList<>(kept.parameters());
        parameters.add(likes);
        return new AccessFilterSql("(" + kept.condition() + " AND NOT (" + keyColumn + " LIKE ANY(?)))", parameters);
    }

    /** A key or a {@code *} pattern as a {@code LIKE} pattern: what LIKE reads as a wildcard escaped. */
    private static String like(String pattern) {
        StringBuilder like = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '\\', '%', '_' -> like.append('\\').append(c);
                case '*' -> like.append('%');
                default -> like.append(c);
            }
        }
        return like.toString();
    }

    private static AccessFilterSql anyIn(String column, String[] values) {
        return new AccessFilterSql(column + " = ANY(?)", List.<Object>of((Object) values));
    }

    private static AccessFilterSql anyOf(AccessFilter.AnyOf any, String ownerColumn, String keyColumn) {
        List<String> conditions = new ArrayList<>();
        List<Object> parameters = new ArrayList<>();
        for (AccessFilter filter : any.filters()) {
            AccessFilterSql part = of(filter, ownerColumn, keyColumn);
            conditions.add(part.condition());
            parameters.addAll(part.parameters());
        }
        return new AccessFilterSql("(" + String.join(" OR ", conditions) + ")", parameters);
    }

    /** {@code before} followed by the condition's parameters, for a query whose condition stands last. */
    public Object[] appendedTo(Object... before) {
        List<Object> all = new ArrayList<>(List.of(before));
        all.addAll(this.parameters);
        return all.toArray();
    }
}

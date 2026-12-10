package ai.mindconnect.jdbc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * A condition of a {@code WHERE} clause together with the parameters of its placeholders, put together
 * from small parts instead of by string concatenation: a column in a set of values, a column matching
 * none of some {@code *} patterns, and conditions joined by {@code OR} and {@code AND}. Hand
 * {@link #sql()} to the statement and {@link #parametersAfter} to {@link Sql}.
 *
 * <p>A set of values is bound as one {@code String[]} parameter, in sorted order, so the statement keeps
 * one placeholder however many values there are.
 *
 * @param sql        the condition, in parentheses where it has more than one part
 * @param parameters for the condition's placeholders, in their order
 */
public record SqlCondition(String sql, List<Object> parameters) {

    /** Lets every row through. */
    public static final SqlCondition TRUE = new SqlCondition("TRUE", List.of());

    /** Lets no row through. */
    public static final SqlCondition FALSE = new SqlCondition("FALSE", List.of());

    public SqlCondition {
        parameters = List.copyOf(parameters);
    }

    /** {@code column = ANY(?)}: the column holds one of {@code values}. */
    public static SqlCondition in(String column, Collection<String> values) {
        return new SqlCondition(column + " = ANY(?)", array(values.stream().sorted().toArray(String[]::new)));
    }

    /**
     * {@code NOT (column LIKE ANY(?))}: the column matches none of {@code patterns}, where {@code *} stands
     * for any run of characters and every other character for itself.
     */
    public static SqlCondition notLike(String column, Collection<String> patterns) {
        String[] likes = patterns.stream().map(SqlCondition::like).sorted().toArray(String[]::new);
        return new SqlCondition("NOT (" + column + " LIKE ANY(?))", array(likes));
    }

    /** Any of {@code conditions}; {@link #FALSE} for none. */
    public static SqlCondition or(List<SqlCondition> conditions) {
        if (conditions.isEmpty()) return FALSE;
        if (conditions.size() == 1) return conditions.getFirst();
        List<String> parts = new ArrayList<>();
        List<Object> parameters = new ArrayList<>();
        for (SqlCondition condition : conditions) {
            parts.add(condition.sql());
            parameters.addAll(condition.parameters());
        }
        return new SqlCondition("(" + String.join(" OR ", parts) + ")", parameters);
    }

    /** This condition and {@code other}. */
    public SqlCondition and(SqlCondition other) {
        List<Object> both = new ArrayList<>(parameters);
        both.addAll(other.parameters());
        return new SqlCondition("(" + sql + " AND " + other.sql() + ")", both);
    }

    /** {@code before} followed by this condition's parameters, for a statement whose condition stands last. */
    public Object[] parametersAfter(Object... before) {
        List<Object> all = new ArrayList<>(List.of(before));
        all.addAll(parameters);
        return all.toArray();
    }

    /** The one parameter of an array: not spread into the list as {@code List.of(values)} would. */
    private static List<Object> array(String[] values) {
        return List.of((Object) values);
    }

    /** A {@code *} pattern as a {@code LIKE} pattern: what LIKE reads as a wildcard escaped. */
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
}

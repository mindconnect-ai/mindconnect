package ai.mindconnect.agent.access.sql;

import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.jdbc.SqlCondition;

/**
 * An {@link AccessFilter} as a condition of a SQL query, for a store on Postgres: the owners as
 * {@code owner = ANY(?)}, the keys as {@code key = ANY(?)}; keys left out by pattern as
 * {@code NOT (key LIKE ANY(?))}. Maps the filter's variants onto {@link SqlCondition}, which does the SQL.
 */
public final class AccessFilterSql {

    private AccessFilterSql() {
    }

    /** {@code filter} on a table whose owner and key stand in {@code ownerColumn} and {@code keyColumn}. */
    public static SqlCondition of(AccessFilter filter, String ownerColumn, String keyColumn) {
        return switch (filter) {
            case AccessFilter.All ignored -> SqlCondition.TRUE;
            case AccessFilter.None ignored -> SqlCondition.FALSE;
            case AccessFilter.OwnedBy ownedBy -> SqlCondition.in(ownerColumn,
                    ownedBy.owners().stream().map(owner -> owner.value()).toList());
            case AccessFilter.Keys keys -> SqlCondition.in(keyColumn, keys.keys());
            case AccessFilter.AnyOf any -> SqlCondition.or(any.filters().stream()
                    .map(part -> of(part, ownerColumn, keyColumn)).toList());
            case AccessFilter.Except except -> of(except.filter(), ownerColumn, keyColumn)
                    .and(SqlCondition.notLike(keyColumn, except.patterns()));
        };
    }
}

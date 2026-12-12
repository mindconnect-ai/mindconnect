package ai.mindconnect.agent.migration.adapter.pg;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored sessions, messages, managed agents and workflows in Postgres: the {@code doc} of the rows
 * of {@code mc_session}, {@code mc_session_message}, {@code mc_managed_agent} and {@code mc_workflow}
 * in the namespace of the current call (the workflow table's partition). A table that is not there holds nothing.
 */
public final class PgStoredDocuments implements StoredDocuments {

    private final Sql sql;
    private final ScopeSupplier scope;

    public PgStoredDocuments(Sql sql, ScopeSupplier scope) {
        this.sql = sql;
        this.scope = scope;
    }

    /** A row's key beside its namespace, and its document. */
    private record Row(List<Object> keyValues, String doc) { }

    /** Where documents of a kind lie: the table, its namespace column and the columns that key a row in it. */
    private record Table(String name, String namespaceColumn, List<String> keyColumns) { }

    @Override
    public int rewrite(Kind kind, Set<String> keys, Change change) {
        Table table = switch (kind) {
            case SESSION -> new Table("mc_session", "namespace", List.of("id"));
            case MESSAGE -> new Table("mc_session_message", "namespace", List.of("session_id", "seq"));
            case MANAGED_AGENT -> new Table("mc_managed_agent", "namespace", List.of("id"));
            case WORKFLOW -> new Table("mc_workflow", "partition_key", List.of("id"));
        };
        if (keys.isEmpty() || !Boolean.TRUE.equals(
                sql.scalar("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table.name()))) {
            return 0;
        }
        String namespace = scope.namespace().value();
        List<Object> params = new ArrayList<>();
        params.add(namespace);
        List<String> named = new ArrayList<>();
        for (String key : keys) {
            named.add("doc::text LIKE ?");
            params.add("%\"" + key + "\"%");
        }
        String keyColumns = String.join(", ", table.keyColumns());
        List<Row> rows = sql.query("SELECT " + keyColumns + ", doc::text AS doc FROM " + table.name() + " WHERE "
                        + table.namespaceColumn() + " = ? AND (" + String.join(" OR ", named) + ") ORDER BY " + keyColumns,
                row -> {
                    List<Object> keyValues = new ArrayList<>();
                    for (String column : table.keyColumns()) {
                        keyValues.add(row.raw().getObject(column));
                    }
                    return new Row(keyValues, row.string("doc"));
                }, params.toArray());
        String keyMatch = table.keyColumns().stream().map(column -> " AND " + column + " = ?")
                .collect(Collectors.joining());
        int written = 0;
        for (Row row : rows) {
            ObjectNode document = object(row.doc());
            if (change.apply(document)) {
                List<Object> update = new ArrayList<>(List.of(Jsonb.of(document.toString()), namespace));
                update.addAll(row.keyValues());
                sql.update("UPDATE " + table.name() + " SET doc = ? WHERE " + table.namespaceColumn() + " = ?" + keyMatch,
                        update.toArray());
                written++;
            }
        }
        return written;
    }

    private ObjectNode object(String text) {
        try {
            JsonNode document = sql.json().mapper().readTree(text);
            if (document instanceof ObjectNode object) return object;
            throw new IllegalStateException("A stored document is not an object: " + text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored document is not JSON", e);
        }
    }
}

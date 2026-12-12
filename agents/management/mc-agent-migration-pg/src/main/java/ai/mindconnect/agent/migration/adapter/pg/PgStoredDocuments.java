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
 * The stored sessions, messages, steering, managed agents and workflows in Postgres: the {@code doc} of the rows
 * of {@code mc_session}, {@code mc_session_message}, {@code mc_session_steering}, {@code mc_managed_agent} and
 * {@code mc_workflow} in the namespace of the current call (the workflow table's partition); and the tasks of
 * the installation, every row of {@code mc_task}, as an object of its {@code id}, {@code type}, {@code payload}
 * and {@code state}, of which the payload and the state are written back. A table that is not there holds nothing.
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
        if (keys.isEmpty() || !exists(kind == Kind.TASK ? "mc_task" : table(kind).name())) {
            return 0;
        }
        return kind == Kind.TASK ? rewriteTasks(keys, change) : rewrite(table(kind), keys, change);
    }

    private boolean exists(String table) {
        return Boolean.TRUE.equals(sql.scalar("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table));
    }

    private static Table table(Kind kind) {
        return switch (kind) {
            case SESSION -> new Table("mc_session", "namespace", List.of("id"));
            case MESSAGE -> new Table("mc_session_message", "namespace", List.of("session_id", "seq"));
            case MANAGED_AGENT -> new Table("mc_managed_agent", "namespace", List.of("id"));
            case WORKFLOW -> new Table("mc_workflow", "partition_key", List.of("id"));
            case STEERING -> new Table("mc_session_steering", "namespace", List.of("session_id"));
            case TASK -> throw new IllegalArgumentException("Tasks are no namespace's");
        };
    }

    private int rewrite(Table table, Set<String> keys, Change change) {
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

    /** A task as it is rewritten: its id, type, payload and state. */
    private record Task(String id, String type, String payload, String state) { }

    private int rewriteTasks(Set<String> keys, Change change) {
        List<Object> params = new ArrayList<>();
        List<String> named = new ArrayList<>();
        for (String key : keys) {
            named.add("payload::text LIKE ? OR state::text LIKE ?");
            params.add("%\"" + key + "\"%");
            params.add("%\"" + key + "\"%");
        }
        List<Task> tasks = sql.query("SELECT id, type, payload::text AS payload, state::text AS state FROM mc_task WHERE "
                        + String.join(" OR ", named) + " ORDER BY id",
                row -> new Task(row.string("id"), row.string("type"), row.string("payload"), row.string("state")),
                params.toArray());
        int written = 0;
        for (Task task : tasks) {
            ObjectNode document = sql.json().mapper().createObjectNode();
            document.put("id", task.id());
            document.put("type", task.type());
            document.set("payload", object(task.payload()));
            document.set("state", object(task.state()));
            if (change.apply(document)) {
                sql.update("UPDATE mc_task SET payload = ?, state = ? WHERE id = ?",
                        Jsonb.of(document.get("payload").toString()), Jsonb.of(document.get("state").toString()), task.id());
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

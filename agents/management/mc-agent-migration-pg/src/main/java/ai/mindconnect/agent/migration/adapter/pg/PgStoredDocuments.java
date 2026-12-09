package ai.mindconnect.agent.migration.adapter.pg;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored sessions, managed agents and workflows in Postgres: the {@code doc} of the rows of
 * {@code mc_session}, {@code mc_managed_agent} and {@code mc_workflow} in the namespace of the
 * current call (the workflow table's partition). A table that is not there holds nothing.
 */
public final class PgStoredDocuments implements StoredDocuments {

    private final Sql sql;
    private final ScopeSupplier scope;

    public PgStoredDocuments(Sql sql, ScopeSupplier scope) {
        this.sql = sql;
        this.scope = scope;
    }

    private record Row(String id, String doc) { }

    @Override
    public int rewrite(Kind kind, Set<String> keys, Change change) {
        String table = switch (kind) {
            case SESSION -> "mc_session";
            case MANAGED_AGENT -> "mc_managed_agent";
            case WORKFLOW -> "mc_workflow";
        };
        String namespaceColumn = kind == Kind.WORKFLOW ? "partition_key" : "namespace";
        if (keys.isEmpty() || !Boolean.TRUE.equals(
                sql.scalar("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "public." + table))) {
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
        List<Row> rows = sql.query("SELECT id, doc::text AS doc FROM " + table + " WHERE " + namespaceColumn + " = ? AND ("
                        + String.join(" OR ", named) + ") ORDER BY id",
                row -> new Row(row.string("id"), row.string("doc")), params.toArray());
        int written = 0;
        for (Row row : rows) {
            ObjectNode document = object(row.doc());
            if (change.apply(document)) {
                sql.update("UPDATE " + table + " SET doc = ? WHERE " + namespaceColumn + " = ? AND id = ?",
                        Jsonb.of(document.toString()), namespace, row.id());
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

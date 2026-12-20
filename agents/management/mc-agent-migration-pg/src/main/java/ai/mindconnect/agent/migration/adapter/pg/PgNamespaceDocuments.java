package ai.mindconnect.agent.migration.adapter.pg;

import java.util.LinkedHashMap;
import java.util.Map;

import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The namespace documents in Postgres: the {@code doc} of each row of
 * {@code mc_namespace}, a table of the whole installation. A database without
 * the table has no namespaces, and nothing is read.
 */
public final class PgNamespaceDocuments implements NamespaceDocuments {

    private final Sql sql;

    public PgNamespaceDocuments(Sql sql) {
        this.sql = sql;
    }

    @Override
    public Map<String, ObjectNode> withOwnerOrMembers() {
        Map<String, ObjectNode> found = new LinkedHashMap<>();
        if (!Boolean.TRUE.equals(sql.scalar("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "mc_namespace"))) {
            return found;
        }
        // doc -> 'owner' is a JSON null, not an SQL one, when the field is there with null: such a document counts too.
        sql.query("SELECT id, doc::text AS doc FROM mc_namespace "
                        + "WHERE doc -> 'owner' IS NOT NULL OR doc -> 'members' IS NOT NULL ORDER BY id",
                row -> Map.entry(row.string("id"), object(row.string("doc"))))
                .forEach(entry -> found.put(entry.getKey(), entry.getValue()));
        return found;
    }

    @Override
    public Map<String, ObjectNode> all() {
        Map<String, ObjectNode> found = new LinkedHashMap<>();
        if (!Boolean.TRUE.equals(sql.scalar("SELECT to_regclass(?) IS NOT NULL", Boolean.class, "mc_namespace"))) {
            return found;
        }
        sql.query("SELECT id, doc::text AS doc FROM mc_namespace ORDER BY id",
                row -> Map.entry(row.string("id"), object(row.string("doc"))))
                .forEach(entry -> found.put(entry.getKey(), entry.getValue()));
        return found;
    }

    @Override
    public void replace(String id, ObjectNode document) {
        sql.update("UPDATE mc_namespace SET doc = ? WHERE id = ?", Jsonb.of(document.toString()), id);
    }

    private ObjectNode object(String text) {
        ObjectMapper json = sql.json().mapper();
        try {
            JsonNode document = json.readTree(text);
            if (document instanceof ObjectNode object) return object;
            throw new IllegalStateException("A namespace document is not an object: " + text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A namespace document is not JSON", e);
        }
    }
}

package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.service.LegacyStoreSource;
import com.fasterxml.jackson.core.type.TypeReference;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** The stores of before 0.9 in Postgres: a table {@code vs_<namespace>__<store>} each, in the application's database. */
public final class VsTableLegacyStoreSource implements LegacyStoreSource {

    private static final TypeReference<Map<String, String>> META = new TypeReference<>() {};

    private final Supplier<DataSource> database;

    public VsTableLegacyStoreSource(Supplier<DataSource> database) {
        this.database = database;
    }

    @Override
    public Map<String, Supplier<List<LegacyChunk>>> stores(Namespace namespace) {
        String prefix = "vs_" + namespace.value().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "__";
        Sql sql = Sql.of(database.get());
        Map<String, Supplier<List<LegacyChunk>>> stores = new LinkedHashMap<>();
        for (String table : sql.query("SELECT table_name FROM information_schema.tables"
                        + " WHERE table_schema = current_schema() AND table_name LIKE ? ESCAPE '\\' ORDER BY table_name",
                row -> row.string("table_name"), prefix.replace("_", "\\_") + "%")) {
            stores.put(table.substring(prefix.length()), () -> read(sql, table));
        }
        return stores;
    }

    private static List<LegacyChunk> read(Sql sql, String table) {
        return sql.query("SELECT chunk_id, file_id, ordinal, content, metadata, embedding::text AS embedding FROM \""
                        + table.replace("\"", "\"\"") + "\"",
                row -> new LegacyChunk(row.string("chunk_id"), row.string("file_id"), row.integer("ordinal"),
                        row.string("content"), row.json("metadata", META), vector(row.string("embedding"))));
    }

    private static float[] vector(String text) {
        String inner = text.strip();
        inner = inner.substring(1, inner.length() - 1);
        if (inner.isBlank()) {
            return new float[0];
        }
        String[] parts = inner.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vector[i] = Float.parseFloat(parts[i].strip());
        }
        return vector;
    }
}

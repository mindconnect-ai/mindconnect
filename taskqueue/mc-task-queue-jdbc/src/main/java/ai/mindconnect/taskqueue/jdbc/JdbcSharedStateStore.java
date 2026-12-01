package ai.mindconnect.taskqueue.jdbc;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.taskqueue.SharedStateStore;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Postgres-backed {@link SharedStateStore}. The claim's atomicity is
 * {@code INSERT … ON CONFLICT DO NOTHING}: of any number of concurrent
 * claimers — across every node — exactly the one whose insert lands answers
 * {@code true}. Values are stored as JSONB, read back as plain JSON values.
 */
public final class JdbcSharedStateStore implements SharedStateStore {

    private final Sql sql;
    private final Json json;

    public JdbcSharedStateStore(DataSource dataSource, JsonMapperFactory json) {
        this.sql = Sql.of(dataSource);
        this.json = new Json(json);
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}). */
    public JdbcSharedStateStore initSchema() {
        sql.executeResource(JdbcSharedStateStore.class, "schema-shared-state-postgres.sql");
        return this;
    }

    @Override
    public boolean putIfAbsent(String id, String key, Object value) {
        return sql.update("INSERT INTO mc_shared_state (id, key, value) VALUES (?,?,?::jsonb) "
                + "ON CONFLICT DO NOTHING", id, key, json.write(value)) > 0;
    }

    @Override
    public void put(String id, String key, Object value) {
        sql.update("INSERT INTO mc_shared_state (id, key, value) VALUES (?,?,?::jsonb) "
                + "ON CONFLICT (id, key) DO UPDATE SET value = EXCLUDED.value", id, key, json.write(value));
    }

    @Override
    public Optional<Object> get(String id, String key) {
        return sql.queryOne("SELECT value FROM mc_shared_state WHERE id = ? AND key = ?",
                row -> json.readValue(row.raw().getString(1)), id, key);
    }

    @Override
    public Map<String, Object> all(String id) {
        Map<String, Object> all = new LinkedHashMap<>();
        sql.query("SELECT key, value FROM mc_shared_state WHERE id = ? ORDER BY key",
                        row -> Map.entry(row.raw().getString(1), json.readValue(row.raw().getString(2))), id)
                .forEach(entry -> all.put(entry.getKey(), entry.getValue()));
        return all;
    }

    @Override
    public boolean remove(String id, String key) {
        return sql.update("DELETE FROM mc_shared_state WHERE id = ? AND key = ?", id, key) > 0;
    }

    @Override
    public int clear(String id) {
        return sql.update("DELETE FROM mc_shared_state WHERE id = ?", id);
    }
}

package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;

import java.util.List;

/** What each store of each namespace lists: a row of {@value #TABLE} per entity, in the order they were added. */
public final class PgVectorStoreMemberRepository implements VectorStoreMemberRepository {

    static final String TABLE = "mc_vector_store_member";

    private final Sql sql;
    private final ScopeSupplier scope;

    public PgVectorStoreMemberRepository(Sql sql, ScopeSupplier scope) {
        this.sql = sql;
        this.scope = scope;
    }

    void createSchema() {
        sql.execute("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                + " namespace text NOT NULL,"
                + " store_id text NOT NULL,"
                + " entity_type text NOT NULL,"
                + " source text NOT NULL,"
                + " container text NOT NULL,"
                + " entity_id text NOT NULL,"
                + " added_at timestamptz NOT NULL DEFAULT clock_timestamp(),"
                + " PRIMARY KEY (namespace, store_id, entity_type, source, container, entity_id));"
                + " CREATE INDEX IF NOT EXISTS " + TABLE + "_entity_idx ON " + TABLE
                + " (namespace, entity_type, source, container, entity_id)");
    }

    @Override
    public List<EntityRef> findAll(String store) {
        return sql.query("SELECT entity_type, source, container, entity_id FROM " + TABLE
                        + " WHERE namespace = ? AND store_id = ? ORDER BY added_at, entity_type, source, container, entity_id",
                row -> new EntityRef(EntityType.fromWire(row.string("entity_type")), row.string("source"),
                        row.string("container"), row.string("entity_id")),
                scope.namespace().value(), VectorStoreDefinition.keyOf(store));
    }

    @Override
    public List<String> findStores(EntityRef member) {
        return sql.query("SELECT store_id FROM " + TABLE + " WHERE namespace = ?"
                        + " AND entity_type = ? AND source = ? AND container = ? AND entity_id = ? ORDER BY store_id",
                row -> row.string("store_id"),
                scope.namespace().value(), member.type().wireName(), member.source(), member.container(), member.id());
    }

    @Override
    public void save(String store, EntityRef member) {
        sql.update("INSERT INTO " + TABLE + " (namespace, store_id, entity_type, source, container, entity_id)"
                        + " VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                scope.namespace().value(), VectorStoreDefinition.keyOf(store), member.type().wireName(), member.source(),
                member.container(), member.id());
    }

    @Override
    public void delete(String store, EntityRef member) {
        sql.update("DELETE FROM " + TABLE + " WHERE namespace = ? AND store_id = ?"
                        + " AND entity_type = ? AND source = ? AND container = ? AND entity_id = ?",
                scope.namespace().value(), VectorStoreDefinition.keyOf(store), member.type().wireName(), member.source(),
                member.container(), member.id());
    }

    @Override
    public void deleteAll(String store) {
        sql.update("DELETE FROM " + TABLE + " WHERE namespace = ? AND store_id = ?",
                scope.namespace().value(), VectorStoreDefinition.keyOf(store));
    }
}

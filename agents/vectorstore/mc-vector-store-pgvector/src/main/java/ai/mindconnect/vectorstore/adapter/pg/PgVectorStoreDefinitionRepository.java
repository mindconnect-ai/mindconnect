package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.service.StoredDefinition;

import java.util.List;
import java.util.Optional;

/**
 * The store definitions of each namespace, a row of {@code mc_vector_store_instance} each in the shape of
 * {@link StoredDefinition}, keyed by {@code (namespace, id)}; the scope and its reference stand beside the
 * document. Deleting one deletes what it lists.
 */
public final class PgVectorStoreDefinitionRepository implements VectorStoreDefinitionRepository {

    private final DocumentTable<StoredDefinition> instances;
    private final Sql sql;
    private final ScopeSupplier scope;

    public PgVectorStoreDefinitionRepository(Sql sql, ScopeSupplier scope) {
        this.sql = sql;
        this.scope = scope;
        this.instances = DocumentTable.of(StoredDefinition.class)
                .table("mc_vector_store_instance")
                .partitionKey("namespace", "TEXT", i -> scope.namespace().value())
                .id("id", "TEXT", i -> VectorStoreDefinition.keyOf(i.name()))
                .requiredColumn("name", "TEXT", StoredDefinition::name)
                .requiredColumn("scope", "TEXT", StoredDefinition::scope)
                .column("scope_ref", "TEXT", StoredDefinition::scopeRef)
                .index("namespace", "scope", "scope_ref")
                .build(sql);
    }

    void createSchema() {
        instances.createSchema();
    }

    @Override
    public List<VectorStoreDefinition> findAll() {
        return instances.find("WHERE namespace = ? ORDER BY id", scope.namespace().value()).stream()
                .map(StoredDefinition::toDefinition).toList();
    }

    @Override
    public Optional<VectorStoreDefinition> findById(String name) {
        return instances.findById(scope.namespace().value(), VectorStoreDefinition.keyOf(name))
                .map(StoredDefinition::toDefinition);
    }

    @Override
    public void save(VectorStoreDefinition definition) {
        instances.save(StoredDefinition.from(definition));
    }

    /** The existing row, read {@code FOR UPDATE}, wins; without one the candidate is inserted. */
    @Override
    public VectorStoreDefinition saveIfAbsent(VectorStoreDefinition definition) {
        StoredDefinition candidate = StoredDefinition.from(definition);
        StoredDefinition stored = instances.compute(scope.namespace().value(), definition.key(),
                current -> current.orElse(candidate));
        return stored == candidate ? definition : stored.toDefinition();
    }

    @Override
    public void deleteById(String name) {
        instances.deleteById(scope.namespace().value(), VectorStoreDefinition.keyOf(name));
        sql.update("DELETE FROM " + PgVectorStoreMemberRepository.TABLE + " WHERE namespace = ? AND store_id = ?",
                scope.namespace().value(), VectorStoreDefinition.keyOf(name));
    }
}

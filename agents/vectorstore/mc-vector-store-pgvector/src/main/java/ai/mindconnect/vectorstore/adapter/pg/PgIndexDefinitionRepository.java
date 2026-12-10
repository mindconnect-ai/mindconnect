package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;

import java.util.List;
import java.util.Optional;

/** The index definitions each namespace saved, a row of {@code mc_vector_store_index} each, keyed by name. */
public final class PgIndexDefinitionRepository implements IndexDefinitionRepository {

    private final DocumentTable<IndexDefinition> indexes;
    private final ScopeSupplier scope;

    public PgIndexDefinitionRepository(Sql sql, ScopeSupplier scope) {
        this.scope = scope;
        this.indexes = DocumentTable.of(IndexDefinition.class)
                .table("mc_vector_store_index")
                .partitionKey("namespace", "TEXT", i -> scope.namespace().value())
                .id("id", "TEXT", IndexDefinition::name)
                .build(sql);
    }

    void createSchema() {
        indexes.createSchema();
    }

    @Override
    public List<IndexDefinition> findAll() {
        return indexes.find("WHERE namespace = ? ORDER BY id", scope.namespace().value());
    }

    @Override
    public Optional<IndexDefinition> findById(String name) {
        return indexes.findById(scope.namespace().value(), name);
    }

    @Override
    public void save(IndexDefinition index) {
        indexes.save(index);
    }

    @Override
    public void deleteById(String name) {
        indexes.deleteById(scope.namespace().value(), name);
    }
}

package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.Versions;
import ai.mindconnect.jdbc.DocumentTable;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

import java.util.List;
import java.util.Optional;

/**
 * The templates of each namespace, a row of {@code mc_vector_store_template} each, keyed by
 * {@code (namespace, id)} where the id is the key of the name — so a name finds the record it found on files.
 */
public final class PgVectorStoreTemplateRepository implements VectorStoreTemplateRepository {

    private final DocumentTable<VectorStoreTemplate> templates;
    private final ScopeSupplier scope;

    public PgVectorStoreTemplateRepository(Sql sql, ScopeSupplier scope) {
        this.scope = scope;
        this.templates = DocumentTable.of(VectorStoreTemplate.class)
                .table("mc_vector_store_template")
                .partitionKey("namespace", "TEXT", t -> scope.namespace().value())
                .id("id", "TEXT", t -> VectorStoreDefinition.keyOf(t.name()))
                .requiredColumn("name", "TEXT", VectorStoreTemplate::name)
                .build(sql);
    }

    void createSchema() {
        templates.createSchema();
    }

    @Override
    public List<VectorStoreTemplate> findAll() {
        return templates.find("WHERE namespace = ? ORDER BY id", scope.namespace().value());
    }

    @Override
    public Optional<VectorStoreTemplate> findById(String name) {
        return templates.findById(scope.namespace().value(), VectorStoreDefinition.keyOf(name));
    }

    /** Checks the version against the row read {@code FOR UPDATE} and stores it one higher, in one transaction. */
    @Override
    public VectorStoreTemplate save(VectorStoreTemplate template) {
        return templates.compute(scope.namespace().value(), VectorStoreDefinition.keyOf(template.name()), current ->
                template.withVersion(Versions.next(current.flatMap(VectorStoreTemplate::version).orElse(null),
                        template.version().orElse(null), "VectorStoreTemplate", template.name())));
    }

    @Override
    public void deleteById(String name) {
        templates.deleteById(scope.namespace().value(), VectorStoreDefinition.keyOf(name));
    }
}

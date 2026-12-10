package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

/**
 * The vector stores' records in Postgres: {@code mc_vector_store_template}, {@code mc_vector_store_instance},
 * {@code mc_vector_store_index} and {@code mc_vector_store_member}, every row carrying its namespace.
 */
public final class PgVectorStorePersistence implements VectorStorePersistence {

    private final PgVectorStoreTemplateRepository templateRepository;
    private final PgVectorStoreDefinitionRepository definitionRepository;
    private final PgIndexDefinitionRepository indexRepository;
    private final PgVectorStoreMemberRepository memberRepository;

    public PgVectorStorePersistence(Sql sql, ScopeSupplier scope) {
        this.templateRepository = new PgVectorStoreTemplateRepository(sql, scope);
        this.definitionRepository = new PgVectorStoreDefinitionRepository(sql, scope);
        this.indexRepository = new PgIndexDefinitionRepository(sql, scope);
        this.memberRepository = new PgVectorStoreMemberRepository(sql, scope);
    }

    /** Creates the tables that are missing. */
    public PgVectorStorePersistence initSchema() {
        templateRepository.createSchema();
        definitionRepository.createSchema();
        indexRepository.createSchema();
        memberRepository.createSchema();
        return this;
    }

    @Override
    public VectorStoreTemplateRepository templates() {
        return templateRepository;
    }

    @Override
    public VectorStoreDefinitionRepository definitions() {
        return definitionRepository;
    }

    @Override
    public IndexDefinitionRepository indexes() {
        return indexRepository;
    }

    @Override
    public VectorStoreMemberRepository members() {
        return memberRepository;
    }
}

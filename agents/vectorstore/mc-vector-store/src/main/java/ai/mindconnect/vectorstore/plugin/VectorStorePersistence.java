package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryIndexDefinitionRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreMemberRepository;
import ai.mindconnect.vectorstore.adapter.memory.InMemoryVectorStoreTemplateRepository;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;
import ai.mindconnect.vectorstore.service.RepositorySet;

/**
 * Where the vector stores keep templates, definitions, index definitions and members — on files, in a
 * database, in memory — which a store plugin provides and the {@link VectorStorePlugin} serves. Asked once,
 * when the runtime first needs the vector stores.
 */
public interface VectorStorePersistence {

    VectorStoreTemplateRepository templates();

    VectorStoreDefinitionRepository definitions();

    IndexDefinitionRepository indexes();

    VectorStoreMemberRepository members();

    /** The four repositories as the service takes them. */
    default RepositorySet repositories() {
        return new RepositorySet(templates(), definitions(), indexes(), members());
    }

    /** Everything on the heap, per namespace: the default where no store plugin provides another. */
    static VectorStorePersistence inMemory(ScopeSupplier scope) {
        RepositorySet heap = new RepositorySet(new InMemoryVectorStoreTemplateRepository(scope),
                new InMemoryVectorStoreDefinitionRepository(scope), new InMemoryIndexDefinitionRepository(scope),
                new InMemoryVectorStoreMemberRepository(scope));
        return new VectorStorePersistence() {
            @Override public VectorStoreTemplateRepository templates() { return heap.templateRepository(); }
            @Override public VectorStoreDefinitionRepository definitions() { return heap.definitionRepository(); }
            @Override public IndexDefinitionRepository indexes() { return heap.indexRepository(); }
            @Override public VectorStoreMemberRepository members() { return heap.memberRepository(); }
        };
    }
}

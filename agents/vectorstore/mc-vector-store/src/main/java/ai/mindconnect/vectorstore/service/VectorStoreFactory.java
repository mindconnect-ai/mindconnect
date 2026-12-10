package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;

/** Makes the {@link VectorStore} handle of a definition: its index, its members, its embedding model. */
public final class VectorStoreFactory {

    private final TemplateCatalog templateCatalog;
    private final NamespaceIndexes namespaceIndexes;
    private final VectorStoreMemberRepository vectorStoreMemberRepository;
    private final EmbeddingModelResolver embeddingModelResolver;
    private final DirectIngestion directIngestion;

    public VectorStoreFactory(TemplateCatalog templateCatalog, NamespaceIndexes namespaceIndexes,
                              VectorStoreMemberRepository vectorStoreMemberRepository,
                              EmbeddingModelResolver embeddingModelResolver, DirectIngestion directIngestion) {
        this.templateCatalog = templateCatalog;
        this.namespaceIndexes = namespaceIndexes;
        this.vectorStoreMemberRepository = vectorStoreMemberRepository;
        this.embeddingModelResolver = embeddingModelResolver;
        this.directIngestion = directIngestion;
    }

    public VectorStore create(VectorStoreDefinition definition) {
        String indexName = indexOf(definition);
        return new DefaultVectorStore(definition, indexName, namespaceIndexes.index(indexName),
                vectorStoreMemberRepository, embeddingModelResolver, directIngestion);
    }

    /** The index a store's chunks live in: its own, else its template's, else the rule by the template's name. */
    public String indexOf(VectorStoreDefinition definition) {
        return definition.index().orElseGet(() -> definition.templateName()
                .flatMap(templateCatalog::find)
                .map(VectorStoreTemplate::effectiveIndex)
                .orElseGet(definition::effectiveIndex));
    }

    public EmbeddingIndex indexFor(VectorStoreDefinition definition) {
        return namespaceIndexes.index(indexOf(definition));
    }

    public String embeddingModelOf(VectorStoreDefinition definition) {
        return embeddingModelResolver.modelOf(definition);
    }
}

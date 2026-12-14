package ai.mindconnect.agent.api.service.vectorstore;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Entry;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Hit;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * The vector stores of the REST API, one method per endpoint: templates, stores, indexes — shown without their
 * passwords —, a stored file ingested ({@link VectorStoreIngestionService}), a document written from chunks, a store's
 * entries, search. The vector store service checks the caller's access itself, in the request's scope.
 *
 * <p>Vector stores are optional in a host application: without them every method throws
 * {@link NotConfiguredException} instead of failing the context at startup.
 */
public class VectorStoreApiService {

    /** How many hits a search answers where it does not say. */
    public static final int DEFAULT_TOP_K = 5;

    /** The outcome of writing a document: its id and how many chunks it has now. */
    public record UpsertedDocument(String id, long chunks) {}

    private final ManagementRuntime runtime;
    private final VectorStoreEditingService editing;
    private final VectorStoreContentService content;
    private final VectorStoreIngestionService ingestion;
    private final ScopeSupplier scope;

    public VectorStoreApiService(ManagementRuntime runtime, VectorStoreEditingService editing,
                                 VectorStoreContentService content, VectorStoreIngestionService ingestion,
                                 ScopeSupplier scope) {
        this.runtime = runtime;
        this.scope = scope;
        this.editing = editing;
        this.content = content;
        this.ingestion = ingestion;
    }

    public List<VectorStoreTemplate> templates() {
        return vectorStoreService().findTemplates();
    }

    /** @return empty, nothing saved, for a template without a name and for the built-in default one */
    public Optional<VectorStoreTemplate> saveTemplate(VectorStoreTemplate template) {
        if (template.name() == null || template.name().isBlank() || isDefault(template.name())) {
            return Optional.empty();
        }
        return Optional.of(vectorStoreService().saveTemplate(template));
    }

    /** @return false, nothing deleted, for the built-in default template */
    public boolean deleteTemplate(String name) {
        if (isDefault(name)) return false;
        vectorStoreService().deleteTemplate(name);
        return true;
    }

    public List<VectorStoreDefinition> listStores() {
        return vectorStoreService().findDefinitions();
    }

    public Optional<VectorStoreDefinition> getStore(String name) {
        return vectorStoreService().findDefinition(name);
    }

    public Optional<VectorStoreDefinition> createStore(String name, String template) {
        return editing.createStore(name, template);
    }

    /** The registration goes; what it indexed stays in the index. */
    public void deleteStore(String name) {
        vectorStoreService().deleteDefinition(name);
    }

    public List<IndexView> indexes() {
        return editing.indexes();
    }

    public IndexView saveIndex(IndexDefinition index) {
        return editing.saveIndex(index);
    }

    /** @return false for a built-in index or one a store still uses */
    public boolean deleteIndex(String name) {
        return vectorStoreService().deleteIndex(name);
    }

    /**
     * A stored file the caller may read, into the store ({@link VectorStoreIngestionService#ingestStoredFile}).
     *
     * @return a human-readable summary
     * @throws IllegalArgumentException for no such file, or one the caller may not read
     */
    public String ingest(String storeName, String fileId) throws IOException {
        return ingestion.ingestStoredFile(storeName, fileId, scope.get().user());
    }

    /**
     * Text with no file behind it, replacing what the document had; the same chunks again are not embedded again.
     *
     * @return empty, nothing written, without chunks or for a chunk without text
     */
    public Optional<UpsertedDocument> putDocument(String storeName, String id, List<TextChunk> chunks) {
        if (chunks == null || chunks.isEmpty() || chunks.stream().anyMatch(c -> c.text() == null || c.text().isBlank())) {
            return Optional.empty();
        }
        VectorStore store = vectorStoreService().getOrCreate(storeName, VectorStoreSpec.of());
        return Optional.of(new UpsertedDocument(id,
                store.index(store.documentRef(id), TextChunk.versionOf(chunks), chunks)));
    }

    public List<Entry> entries(String storeName) {
        return content.entries(storeName);
    }

    /** @return how many entries had the id */
    public int removeEntry(String storeName, String entityId) {
        return content.removeEntry(storeName, entityId);
    }

    /**
     * Every score counts; no entities means every entry of the store.
     *
     * @param topK how many hits at most; {@value #DEFAULT_TOP_K} where it is not positive
     */
    public List<Hit> search(String storeName, String query, int topK, List<EntitySelector> entities,
                            List<MetadataFilter> filters) {
        return content.search(storeName, query, topK > 0 ? topK : DEFAULT_TOP_K, 0,
                Optional.of(entities).filter(picked -> !picked.isEmpty()), filters);
    }

    private static boolean isDefault(String templateName) {
        return VectorStoreTemplate.DEFAULT.equals(templateName);
    }

    /** @throws NotConfiguredException where the application has none */
    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}

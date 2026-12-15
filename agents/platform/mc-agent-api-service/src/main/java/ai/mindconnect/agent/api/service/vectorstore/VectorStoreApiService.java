package ai.mindconnect.agent.api.service.vectorstore;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Entry;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Hit;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService;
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
 * The vector stores of the REST API, one method per endpoint, over the runtime's vector store service and its
 * {@link VectorStoreEditingService}, which check the caller's access in the request's scope; without vector stores
 * every method throws {@link NotConfiguredException} instead of failing the context at startup.
 */
public class VectorStoreApiService {

    public static final int DEFAULT_TOP_K = 5;

    public record UpsertedDocument(String id, long chunks) {}

    private final ManagementRuntime runtime;
    private final VectorStoreContentService content;

    public VectorStoreApiService(ManagementRuntime runtime, VectorStoreContentService content) {
        this.runtime = runtime;
        this.content = content;
    }

    public List<VectorStoreTemplate> templates() {
        return vectorStoreService().findTemplates();
    }

    public Optional<VectorStoreTemplate> saveTemplate(VectorStoreTemplate template) {
        if (template.name() == null || template.name().isBlank() || isDefault(template.name())) {
            return Optional.empty();
        }
        return Optional.of(vectorStoreService().saveTemplate(template));
    }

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
        VectorStoreService vectorStoreService = vectorStoreService();
        vectorStoreService.getOrCreate(name.trim(), VectorStoreSpec.of().withTemplate(template));
        return vectorStoreService.findDefinition(name.trim());
    }

    public void deleteStore(String name) {
        vectorStoreService().deleteDefinition(name);
    }

    public List<IndexView> indexes() {
        return editing().findIndexes();
    }

    public IndexView saveIndex(IndexDefinition index) {
        return editing().saveIndex(index);
    }

    public boolean deleteIndex(String name) {
        return vectorStoreService().deleteIndex(name);
    }

    public String ingest(String storeName, String fileId) throws IOException {
        return editing().ingest(storeName, fileId);
    }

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

    public int removeEntry(String storeName, String entityId) {
        return editing().removeMember(storeName, entityId);
    }

    public List<Hit> search(String storeName, String query, int topK, List<EntitySelector> entities,
                            List<MetadataFilter> filters) {
        return content.search(storeName, query, topK > 0 ? topK : DEFAULT_TOP_K, 0,
                Optional.of(entities).filter(picked -> !picked.isEmpty()), filters);
    }

    private static boolean isDefault(String templateName) {
        return VectorStoreTemplate.DEFAULT.equals(templateName);
    }

    private VectorStoreEditingService editing() {
        vectorStoreService();
        return runtime.get(VectorStoreEditingService.class);
    }

    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}

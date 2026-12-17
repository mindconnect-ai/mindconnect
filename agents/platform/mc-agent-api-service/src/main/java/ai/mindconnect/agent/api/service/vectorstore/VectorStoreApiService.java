package ai.mindconnect.agent.api.service.vectorstore;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Entry;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService.Hit;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingService;
import ai.mindconnect.common.NotFoundException;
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
        return vectorStoreService().getTemplates();
    }

    public VectorStoreTemplate saveTemplate(VectorStoreTemplate template) {
        if (template.name() == null || template.name().isBlank()) {
            throw DomainException.invalid("A template needs a name");
        }
        if (isDefault(template.name())) {
            throw DomainException.invalid("The built-in template '" + VectorStoreTemplate.DEFAULT + "' cannot be overwritten");
        }
        return vectorStoreService().saveTemplate(template);
    }

    public void deleteTemplate(String name) {
        if (isDefault(name)) {
            throw DomainException.invalid("The built-in template '" + VectorStoreTemplate.DEFAULT + "' cannot be deleted");
        }
        vectorStoreService().deleteTemplate(name);
    }

    public List<VectorStoreDefinition> listStores() {
        return vectorStoreService().getDefinitions();
    }

    public Optional<VectorStoreDefinition> getStore(String name) {
        return vectorStoreService().findDefinition(name);
    }

    /**
     * @return empty when the store was not there after it was made
     * @throws NotFoundException for a template that does not exist
     */
    public Optional<VectorStoreDefinition> createStore(String name, String template) {
        if (name == null || name.isBlank()) throw DomainException.invalid("A store needs a name");
        VectorStoreService vectorStoreService = vectorStoreService();
        if (template != null && vectorStoreService.getTemplates().stream().noneMatch(t -> t.name().equals(template))) {
            throw new NotFoundException("There is no vector store template '" + template + "'");
        }
        vectorStoreService.getOrCreate(name.trim(), VectorStoreSpec.of().withTemplate(template));
        return vectorStoreService.findDefinition(name.trim());
    }

    public void deleteStore(String name) {
        vectorStoreService().deleteDefinition(name);
    }

    public List<IndexView> indexes() {
        return editing().getIndexes();
    }

    public IndexView saveIndex(IndexDefinition index) {
        return editing().saveIndex(index);
    }

    public void deleteIndex(String name) {
        if (editing().getIndexes().stream().noneMatch(index -> index.name().equals(name))) {
            throw new NotFoundException("There is no index '" + name + "'");
        }
        if (!vectorStoreService().deleteIndex(name)) {
            throw DomainException.invalid("The built-in index '" + name + "' was never redefined in this namespace");
        }
    }

    public String ingest(String storeName, String fileId) throws IOException {
        return editing().ingest(storeName, fileId);
    }

    public UpsertedDocument putDocument(String storeName, String id, List<TextChunk> chunks) {
        if (chunks == null || chunks.isEmpty() || chunks.stream().anyMatch(c -> c.text() == null || c.text().isBlank())) {
            throw DomainException.invalid("A document needs chunks, each with text");
        }
        VectorStore store = vectorStoreService().getOrCreate(storeName, VectorStoreSpec.of());
        return new UpsertedDocument(id, store.index(store.documentRef(id), TextChunk.versionOf(chunks), chunks));
    }

    public List<Entry> entries(String storeName) {
        return content.entries(storeName);
    }

    public void removeEntry(String storeName, String entityId) {
        if (editing().removeMember(storeName, entityId) == 0) {
            throw new NotFoundException("Store '" + storeName + "' lists no entry " + entityId);
        }
    }

    public List<Hit> search(String storeName, String query, int topK, List<EntitySelector> entities,
                            List<MetadataFilter> filters) {
        if (query == null || query.isBlank()) throw DomainException.invalid("A search needs a query");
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

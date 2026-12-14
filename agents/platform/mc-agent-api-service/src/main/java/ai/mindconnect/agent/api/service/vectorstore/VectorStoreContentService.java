package ai.mindconnect.agent.api.service.vectorstore;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * What a vector store holds in the shape the REST API ({@link VectorStoreApiService}) and the admin screens show it:
 * search hits without their embedding and entries as the index has them; without vector stores every method throws
 * {@link NotConfiguredException}.
 */
public class VectorStoreContentService {

    public record Hit(String entityType, String source, String container, String entityId, String chunkId,
                      int ordinal, String text, Map<String, String> metadata, double score) {}

    public record Entry(String entityType, String source, String container, String entityId, String owner,
                        String version, long chunks) {}

    private final ManagementRuntime runtime;

    public VectorStoreContentService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<Hit> search(String storeName, String query, int topK, double minScore,
                            Optional<List<EntitySelector>> entities, List<MetadataFilter> filters) {
        VectorStore store = vectorStoreService().get(storeName);
        Optional<Set<EntityRef>> within = entities.map(store::select);
        return store.search(query, topK, within, filters).stream()
                .filter(h -> h.score() >= minScore)
                .map(h -> new Hit(h.ref().type().wireName(), h.ref().source(), h.ref().container(), h.ref().id(),
                        h.chunk().id(), h.chunk().ordinal(), h.chunk().text(), h.chunk().metadata(), h.score()))
                .toList();
    }

    public List<Entry> entries(String storeName) {
        return vectorStoreService().get(storeName).findIndexedMembers().stream()
                .map(VectorStoreContentService::entry)
                .toList();
    }

    public static Entry entry(IndexedEntity e) {
        return new Entry(e.ref().type().wireName(), e.ref().source(), e.ref().container(), e.ref().id(),
                e.owner().map(UserId::value).orElse(null), e.version(), e.chunks());
    }

    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}

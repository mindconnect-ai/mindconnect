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
 * What a vector store holds in the shape the REST API ({@link VectorStoreApiService}) shows it:
 * search hits without their embedding and entries as the index has them; without vector stores every method throws
 * {@link NotConfiguredException}.
 */
public class VectorStoreContentService {

    /** A chunk found, named by its entry as a selector names one: {@code id}, {@code type}, {@code source}, {@code container}. */
    public record Hit(String id, String type, String source, String container, String chunkId,
                      int ordinal, String text, Map<String, String> metadata, double score) {}

    /** An entry of a store, named as a selector names one, with the {@code userId} it belongs to. */
    public record Entry(String id, String type, String source, String container, String userId,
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
                .map(h -> new Hit(h.ref().id(), h.ref().type().wireName(), h.ref().source(), h.ref().container(),
                        h.chunk().id(), h.chunk().ordinal(), h.chunk().text(), h.chunk().metadata(), h.score()))
                .toList();
    }

    public List<Entry> entries(String storeName) {
        return vectorStoreService().get(storeName).findIndexedMembers().stream()
                .map(VectorStoreContentService::entry)
                .toList();
    }

    public static Entry entry(IndexedEntity e) {
        return new Entry(e.ref().id(), e.ref().type().wireName(), e.ref().source(), e.ref().container(),
                e.owner().map(UserId::value).orElse(null), e.version(), e.chunks());
    }

    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}

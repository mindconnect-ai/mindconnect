package ai.mindconnect.agent.api.service.vectorstore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.Page;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * What the vector stores hold, for someone who looks through them: how much
 * each store has, its entries by name and its chunks, searched and a page at
 * a time, and what a search finds. Read-only; changing a store is the vector store screen's.
 */
public class VectorStoreContents {

    private final ManagementRuntime runtime;

    public VectorStoreContents(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** A store as an overview shows it; a size is empty when the store cannot say. */
    public record StoreSummary(VectorStoreDefinition definition, String index, OptionalLong entries,
                               OptionalLong chunks) {}

    /** The stores the caller may read, each with its index and how much it holds. */
    public List<StoreSummary> summaries() {
        VectorStoreService vs = stores();
        return vs.getDefinitions().stream().map(definition -> {
            VectorStore store = vs.get(definition.name());
            try {
                List<IndexedEntity> entities = store.findIndexedMembers();
                return new StoreSummary(definition, store.indexName(), OptionalLong.of(entities.size()),
                        OptionalLong.of(entities.stream().mapToLong(IndexedEntity::chunks).sum()));
            } catch (RuntimeException e) {
                return new StoreSummary(definition, store.indexName(), OptionalLong.empty(), OptionalLong.empty());
            }
        }).toList();
    }

    /** An entry under the name a person knows it by: a stored file's name, anything else its id. */
    public record NamedEntry(IndexedEntity entity, String name) {}

    /**
     * One page of what the store lists, counted from 0: the entries whose name, id or type
     * contains {@code query}, all of them without one. A page past the last is the last.
     */
    public Page<NamedEntry> entries(String storeName, String query, int page, int size) {
        String needle = query == null || query.isBlank() ? null : query.toLowerCase(Locale.ROOT);
        List<NamedEntry> matching = stores().get(storeName).findIndexedMembers().stream()
                .map(entity -> new NamedEntry(entity, nameOf(entity.ref())))
                .filter(named -> needle == null
                        || (named.name() + " " + named.entity().ref().id() + " "
                                + named.entity().ref().type().wireName())
                                .toLowerCase(Locale.ROOT).contains(needle))
                .toList();
        int last = Math.max(0, (matching.size() - 1) / size);
        return Page.of(matching, Math.min(page, last), size);
    }

    /** The names of the entries a store lists, by id, in the order it lists them. */
    public Map<String, String> entryNames(String storeName) {
        Map<String, String> names = new LinkedHashMap<>();
        stores().get(storeName).members().forEach(ref -> names.put(ref.id(), nameOf(ref)));
        return names;
    }

    /** One chunk as the index has it, with the name of the entry it was cut from. */
    public record Chunk(String entityType, String entityId, String entryName, String chunkId, int ordinal,
                        String text, Map<String, String> metadata) {}

    /**
     * One page of the chunks of the store's entries, counted from 0 — of one entry when
     * {@code entityId} names it — whose text contains {@code query}. A page
     * past the last is the last.
     */
    public Page<Chunk> chunks(String storeName, String entityId, String query, int page, int size) {
        VectorStore store = stores().get(storeName);
        Map<String, String> names = entryNames(storeName);
        Optional<Set<EntityRef>> within = entityId == null || entityId.isBlank() ? Optional.empty()
                : Optional.of(store.select(List.of(EntitySelector.of(entityId))));
        Optional<String> text = Optional.ofNullable(query).filter(q -> !q.isBlank());
        int current = page;
        ChunkPage found = store.findChunks(within, text, current * size, size);
        int last = (int) Math.max(0, (found.total() - 1) / size);
        if (current > last) {
            current = last;
            found = store.findChunks(within, text, current * size, size);
        }
        return new Page<>(found.chunks().stream()
                .map(chunk -> new Chunk(chunk.ref().type().wireName(), chunk.ref().id(),
                        names.getOrDefault(chunk.ref().id(), chunk.ref().id()), chunk.chunk().id(),
                        chunk.chunk().ordinal(), chunk.chunk().text(), chunk.chunk().metadata()))
                .toList(), current, size, found.total());
    }

    public List<EmbeddingHit> search(String storeName, String query, int topK, double minScore) {
        return stores().get(storeName).search(query, topK, Optional.empty(), List.of()).stream()
                .filter(hit -> hit.score() >= minScore).toList();
    }

    private VectorStoreService stores() {
        return runtime.get(VectorStoreService.class);
    }

    private Optional<FileStore> fileStore() {
        return runtime.find(FileStore.class);
    }

    private String nameOf(EntityRef ref) {
        FileStore fileStore = fileStore().orElse(null);
        if (fileStore == null || !ref.type().equals(EntityType.FILE)) {
            return ref.id();
        }
        try {
            return fileStore.find(FileId.of(ref.id())).map(StoredFile::name).orElse(ref.id() + " (file removed)");
        } catch (RuntimeException e) {
            return ref.id();
        }
    }
}

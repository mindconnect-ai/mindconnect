package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.in.VectorStore;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * One store as {@link AccessCheckedVectorStoreService} hands it out, to a caller who may read it: searching
 * asks the guard for {@link AccessAction#USE}, adding and removing entries for {@link AccessAction#WRITE}.
 */
final class AccessCheckedVectorStore implements VectorStore {

    private final VectorStore store;
    private final AccessResource.VectorStore resource;
    private final Supplier<Optional<AccessGuard>> guard;

    AccessCheckedVectorStore(VectorStore store, AccessResource.VectorStore resource,
                             Supplier<Optional<AccessGuard>> guard) {
        this.store = store;
        this.resource = resource;
        this.guard = guard;
    }

    @Override
    public String name() {
        return store.name();
    }

    @Override
    public VectorStoreDefinition definition() {
        return store.definition();
    }

    @Override
    public String embeddingModel() {
        return store.embeddingModel();
    }

    @Override
    public String indexName() {
        return store.indexName();
    }

    @Override
    public EntityRef documentRef(String id) {
        return store.documentRef(id);
    }

    @Override
    public List<EntityRef> members() {
        return store.members();
    }

    @Override
    public long index(EntityRef ref, String version, List<TextChunk> chunks) {
        require(AccessAction.WRITE);
        return store.index(ref, version, chunks);
    }

    @Override
    public String ingest(EntityRef ref, String name, String text) {
        require(AccessAction.WRITE);
        return store.ingest(ref, name, text);
    }

    @Override
    public boolean isIngested(EntityRef ref) {
        return store.isIngested(ref);
    }

    @Override
    public boolean isIndexed(EntityRef ref) {
        return store.isIndexed(ref);
    }

    @Override
    public void addMember(EntityRef ref) {
        require(AccessAction.WRITE);
        store.addMember(ref);
    }

    @Override
    public void removeMember(EntityRef ref) {
        require(AccessAction.WRITE);
        store.removeMember(ref);
    }

    @Override
    public Set<EntityRef> select(List<EntitySelector> selectors) {
        return store.select(selectors);
    }

    @Override
    public List<IndexedEntity> findIndexedMembers() {
        return store.findIndexedMembers();
    }

    @Override
    public ChunkPage findChunks(Optional<Set<EntityRef>> within, Optional<String> text, int offset, int limit) {
        return store.findChunks(within, text, offset, limit);
    }

    @Override
    public long chunkCount() {
        return store.chunkCount();
    }

    @Override
    public List<EmbeddingHit> search(String query, int topK) {
        require(AccessAction.USE);
        return store.search(query, topK);
    }

    @Override
    public List<EmbeddingHit> search(String query, int topK, Optional<Set<EntityRef>> within,
                                     List<MetadataFilter> filters) {
        require(AccessAction.USE);
        return store.search(query, topK, within, filters);
    }

    private void require(AccessAction action) {
        guard.get().ifPresent(found -> found.require(action, resource));
    }
}

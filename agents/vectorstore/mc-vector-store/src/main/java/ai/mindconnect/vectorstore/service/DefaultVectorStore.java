package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingChunk;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EmbeddingQuery;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One named store as a caller works with it: the entities it lists, searched in the namespace's
 * {@link EmbeddingIndex} under the store's embedding model. Cheap, holds no data of its own.
 *
 * <p>A search only ever sees the store's members — the ref list is the first step of the index's
 * two-step search — and may narrow down further: to some of the members, by metadata.
 */
public final class DefaultVectorStore implements VectorStore {

    private final VectorStoreDefinition definition;
    private final String indexName;
    private final EmbeddingIndex index;
    private final VectorStoreMemberRepository vectorStoreMemberRepository;
    private final EmbeddingModelResolver embeddingModelResolver;
    private final DirectIngestion directIngestion;
    /** Resolved on first need: listing the members must work without an embedding config. */
    private volatile String embeddingModel;

    public DefaultVectorStore(VectorStoreDefinition definition, String indexName, EmbeddingIndex index,
                              VectorStoreMemberRepository vectorStoreMemberRepository,
                              EmbeddingModelResolver embeddingModelResolver, DirectIngestion directIngestion) {
        this.definition = definition;
        this.indexName = indexName;
        this.index = index;
        this.vectorStoreMemberRepository = vectorStoreMemberRepository;
        this.embeddingModelResolver = embeddingModelResolver;
        this.directIngestion = directIngestion;
    }

    @Override
    public String name() {
        return definition.name();
    }

    @Override
    public VectorStoreDefinition definition() {
        return definition;
    }

    @Override
    public String embeddingModel() {
        if (embeddingModel == null) {
            embeddingModel = embeddingModelResolver.modelOf(definition);
        }
        return embeddingModel;
    }

    @Override
    public String indexName() {
        return indexName;
    }

    @Override
    public EntityRef documentRef(String id) {
        return EntityRef.of(EntityType.DOCUMENT, definition.key(), id);
    }

    @Override
    public List<EntityRef> members() {
        return vectorStoreMemberRepository.findAll(name());
    }

    @Override
    public long index(EntityRef ref, String version, List<TextChunk> chunks) {
        if (!version.equals(index.indexedVersion(ref, embeddingModel()).orElse(null))) {
            List<float[]> vectors = chunks.isEmpty() ? List.of()
                    : embeddingModelResolver.embed(definition, chunks.stream().map(TextChunk::text).toList());
            List<EmbeddingChunk> embedded = new ArrayList<>(chunks.size());
            for (int i = 0; i < chunks.size(); i++) {
                embedded.add(new EmbeddingChunk("c" + i, i, chunks.get(i).text(), chunks.get(i).metadata(),
                        vectors.get(i)));
            }
            index.replace(ref, definition.owner(), version, embeddingModel(), embedded);
        }
        vectorStoreMemberRepository.save(name(), ref);
        return index.chunkCount(ref, embeddingModel());
    }

    @Override
    public String ingest(EntityRef ref, String name, String text) {
        String version = directIngestion.versionFor(ref, text);
        if (ref.type() == EntityType.FILE && isIndexedAt(ref, version)) {
            addMember(ref);
            return "File '" + name + "' is already indexed — listed in store '" + name() + "'.";
        }
        return directIngestion.ingest(this, ref, version, name, text);
    }

    @Override
    public boolean isIngested(EntityRef ref) {
        // Only a stored file's version can be told without its text.
        return ref.type() == EntityType.FILE && isIndexedAt(ref, directIngestion.versionFor(ref, ""));
    }

    @Override
    public boolean isIndexed(EntityRef ref) {
        return indexedVersion(ref).isPresent();
    }

    @Override
    public void addMember(EntityRef ref) {
        vectorStoreMemberRepository.save(name(), ref);
    }

    @Override
    public void removeMember(EntityRef ref) {
        vectorStoreMemberRepository.delete(name(), ref);
        if (ref.type() == EntityType.DOCUMENT && vectorStoreMemberRepository.findStores(ref).isEmpty()) {
            index.delete(ref);
        }
    }

    @Override
    public Set<EntityRef> select(List<EntitySelector> selectors) {
        Set<EntityRef> picked = new LinkedHashSet<>();
        for (EntityRef member : members()) {
            if (selectors.stream().anyMatch(s -> s.matches(member))) {
                picked.add(member);
            }
        }
        return picked;
    }

    @Override
    public List<IndexedEntity> findIndexedMembers() {
        List<EntityRef> members = members();
        return members.isEmpty() ? List.of() : index.list(EmbeddingQuery.of(embeddingModel(), members));
    }

    @Override
    public ChunkPage findChunks(Optional<Set<EntityRef>> within, Optional<String> text, int offset, int limit) {
        Set<EntityRef> refs = membersWithin(within);
        if (refs.isEmpty()) {
            return ChunkPage.empty();
        }
        return index.chunks(EmbeddingQuery.of(embeddingModel(), refs), text.orElse(null), offset, limit);
    }

    @Override
    public long chunkCount() {
        return findIndexedMembers().stream().mapToLong(IndexedEntity::chunks).sum();
    }

    @Override
    public List<EmbeddingHit> search(String query, int topK) {
        return search(query, topK, Optional.empty(), List.of());
    }

    @Override
    public List<EmbeddingHit> search(String query, int topK, Optional<Set<EntityRef>> within,
                                     List<MetadataFilter> filters) {
        Set<EntityRef> refs = membersWithin(within);
        if (refs.isEmpty()) {
            return List.of();
        }
        EmbeddingQuery q = EmbeddingQuery.of(embeddingModel(), refs);
        for (MetadataFilter filter : filters) {
            q = q.with(filter);
        }
        return index.search(q, embeddingModelResolver.embed(definition, List.of(query)).get(0), topK);
    }

    private Set<EntityRef> membersWithin(Optional<Set<EntityRef>> within) {
        Set<EntityRef> refs = new LinkedHashSet<>(members());
        within.ifPresent(refs::retainAll);
        return refs;
    }

    private boolean isIndexedAt(EntityRef ref, String version) {
        return indexedVersion(ref).filter(version::equals).isPresent();
    }

    /** Without an embedding config the store can have indexed nothing; who goes on to embed gets the config's error. */
    private Optional<String> indexedVersion(EntityRef ref) {
        String model;
        try {
            model = embeddingModel();
        } catch (IllegalStateException e) {
            return Optional.empty();
        }
        return index.indexedVersion(ref, model);
    }
}

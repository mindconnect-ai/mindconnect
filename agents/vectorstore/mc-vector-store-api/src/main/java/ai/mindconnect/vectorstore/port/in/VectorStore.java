package ai.mindconnect.vectorstore.port.in;

import ai.mindconnect.vectorstore.domain.ChunkPage;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One named store as a caller works with it: the members it lists, searched in the namespace's
 * embedding index under the store's embedding model. Obtained from {@link VectorStoreService}; cheap,
 * holds no data of its own.
 *
 * <p>A search only ever sees the store's members and may narrow down further: to some of the
 * members, by metadata.
 */
public interface VectorStore {

    String name();

    VectorStoreDefinition definition();

    /** The key the index keeps this store's vectors under — the embedding model behind the store's config. */
    String embeddingModel();

    /** The name of the index the store keeps its chunks in. */
    String indexName();

    /**
     * A {@code document} of this store: text written straight into it with no file behind it. Its id
     * is the caller's; the store's key keeps two stores' documents apart.
     */
    EntityRef documentRef(String id);

    /** The members, in the order they were added. */
    List<EntityRef> members();

    /**
     * Embeds {@code chunks} as {@code ref}'s text, owned by the store's owner, and lists {@code ref} as a
     * member. When the index already holds {@code ref} at {@code version} under this store's model,
     * nothing is embedded again.
     *
     * @return how many chunks the entity has in the index
     */
    long index(EntityRef ref, String version, List<TextChunk> chunks);

    /**
     * Chunks {@code text} with the direct ingestion and {@link #index indexes} it as {@code ref}: a stored
     * file at a version that changes only with the chunker, anything else at one that changes with the
     * text too. A stored file indexed already is only listed.
     *
     * @param name what the chunks name as their file — shown with every search hit
     * @return a summary for people
     */
    String ingest(EntityRef ref, String name, String text);

    /** Whether {@link #ingest} would embed nothing for {@code ref}: it is indexed at the version ingest uses. */
    boolean isIngested(EntityRef ref);

    /**
     * Whether the index holds {@code ref} under this store's model. Without an embedding config the
     * store can have indexed nothing: false.
     */
    boolean isIndexed(EntityRef ref);

    /** Lists an entity that is — or will be — in the index, without embedding anything. */
    void addMember(EntityRef ref);

    /**
     * Takes {@code ref} off this store. A document of this store, which no other store can list, leaves
     * the index with it; a file or a mail stays there for the other stores and chats that list it.
     */
    void removeMember(EntityRef ref);

    /** The members that any of {@code selectors} picks. */
    Set<EntityRef> select(List<EntitySelector> selectors);

    /** The members as the index knows them: owner, version, chunk count. */
    List<IndexedEntity> findIndexedMembers();

    /**
     * One page of the chunks of this store's members — among {@code within} only (empty for all), whose
     * text contains {@code text} (empty for all).
     */
    ChunkPage findChunks(Optional<Set<EntityRef>> within, Optional<String> text, int offset, int limit);

    long chunkCount();

    /** The {@code topK} chunks of this store's members most similar to {@code query}. */
    List<EmbeddingHit> search(String query, int topK);

    /**
     * The {@code topK} chunks of this store's members most similar to {@code query}, among
     * {@code within} only (empty for all members) and passing {@code filters}.
     */
    List<EmbeddingHit> search(String query, int topK, Optional<Set<EntityRef>> within, List<MetadataFilter> filters);
}

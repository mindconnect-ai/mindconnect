package ai.mindconnect.vectorstore.domain;

/** One chunk as an index lists it: the entity it belongs to and the chunk, without its vector. */
public record IndexedChunk(EntityRef ref, EmbeddingChunk chunk) {}

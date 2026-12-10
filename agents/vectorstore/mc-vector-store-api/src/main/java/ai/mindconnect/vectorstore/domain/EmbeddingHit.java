package ai.mindconnect.vectorstore.domain;

import ai.mindconnect.agent.UserId;

import java.util.Optional;

/** One search result: the entity, its owner, the chunk (without its vector), its cosine similarity. */
public record EmbeddingHit(EntityRef ref, Optional<UserId> owner, EmbeddingChunk chunk, double score) {}

package ai.mindconnect.vectorstore.domain;

import ai.mindconnect.agent.UserId;

import java.util.Optional;

/** One indexed entity under one model: whose it is, which version, how many chunks. */
public record IndexedEntity(EntityRef ref, Optional<UserId> owner, String embeddingModel, String version, long chunks) {}

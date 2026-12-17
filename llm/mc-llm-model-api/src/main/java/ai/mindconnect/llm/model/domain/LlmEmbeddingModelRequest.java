package ai.mindconnect.llm.model.domain;

import java.util.List;

/**
 * What an embedding model sends its provider, resolved by the gateway.
 *
 * @param model the embedding model's name at the provider (e.g. {@code text-embedding-nomic-embed-text-v1.5} in
 *              LM Studio)
 * @param texts what to embed, in the order the vectors come back
 */
public record LlmEmbeddingModelRequest(String model, List<String> texts) {

    public LlmEmbeddingModelRequest {
        texts = List.copyOf(texts);
    }
}

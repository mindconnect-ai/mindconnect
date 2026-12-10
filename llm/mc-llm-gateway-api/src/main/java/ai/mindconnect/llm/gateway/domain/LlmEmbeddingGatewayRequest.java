package ai.mindconnect.llm.gateway.domain;

import java.util.List;

/**
 * Texts to turn into vectors through the config of the given name.
 *
 * @param configName the config's name, or the name of an alias pointing at it
 * @param texts      the texts, embedded in this order
 */
public record LlmEmbeddingGatewayRequest(String configName, List<String> texts) {

    public LlmEmbeddingGatewayRequest {
        if (configName == null || configName.isBlank()) {
            throw new IllegalArgumentException("configName must not be blank");
        }
        texts = List.copyOf(texts);
    }

    public static LlmEmbeddingGatewayRequest of(String configName, List<String> texts) {
        return new LlmEmbeddingGatewayRequest(configName, texts);
    }
}

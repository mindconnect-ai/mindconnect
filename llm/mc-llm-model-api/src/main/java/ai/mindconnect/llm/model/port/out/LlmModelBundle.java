package ai.mindconnect.llm.model.port.out;

import java.util.Map;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;

/**
 * The models one jar contributes, such as our standard ones or one's own: for each provider it serves, by the
 * provider's id, its chat model and, if it has them, its embedding, transcription and speech model. The gateway
 * hands a config to the model registered under the id its provider names. They come as one bundle because they
 * share what they hold — an HTTP client with its threads — which the bundle closes in {@link #close()}; whoever
 * it is given to closes it when done.
 */
public interface LlmModelBundle extends AutoCloseable {

    /** The chat model of each provider served, by the provider's id. */
    Map<LlmModelProviderId, LlmChatModel> chatModels();

    /** The embedding model of each provider served, by the provider's id; none by default. */
    default Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels() {
        return Map.of();
    }

    /** The transcription model of each provider served, by the provider's id; none by default. */
    default Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels() {
        return Map.of();
    }

    /** The speech model of each provider served, by the provider's id; none by default. */
    default Map<LlmModelProviderId, LlmSpeechModel> speechModels() {
        return Map.of();
    }

    /** Nothing to release unless an implementation holds something. */
    @Override
    default void close() {
    }
}

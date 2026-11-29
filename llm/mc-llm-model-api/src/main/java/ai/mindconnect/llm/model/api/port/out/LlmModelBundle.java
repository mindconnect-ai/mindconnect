package ai.mindconnect.llm.model.api.port.out;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;

/**
 * The models one jar contributes, such as our standard ones or one's own: the
 * chat model of each provider it serves, and an embedding and a transcription
 * model if it has them. They come as one bundle because they share what they
 * hold — an HTTP client with its threads — which the bundle closes in
 * {@link #close()}; whoever it is given to closes it when done.
 */
public interface LlmModelBundle extends AutoCloseable {

    /**
     * The chat model of each provider served, by the provider's id: the gateway
     * hands a config to the model registered under the id its provider names.
     */
    Map<LlmModelProviderId, LlmChatModel> chatModel();

    /** The model embeddings go through, if this bundle has one. */
    default Optional<LlmEmbeddingModel> embedding() {
        return Optional.empty();
    }

    /** The model transcriptions go through, if this bundle has one. */
    default Optional<LlmTranscriptionModel> transcription() {
        return Optional.empty();
    }

    /** Nothing to release unless an implementation holds something. */
    @Override
    default void close() {
    }
}

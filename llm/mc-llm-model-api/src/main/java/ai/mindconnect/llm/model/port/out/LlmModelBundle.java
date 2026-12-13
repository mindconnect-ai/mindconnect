package ai.mindconnect.llm.model.port.out;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;

/**
 * The models one jar contributes, such as our standard ones or one's own: the
 * chat model of each provider it serves, and an embedding, a transcription
 * and a speech model if it has them. They come as one bundle because they share what they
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

    /**
     * Transcription models that serve only the providers they are keyed by, such as AssemblyAI, whose API
     * is none of the OpenAI-compatible one: a speech-to-text config of such a provider goes through its
     * model here, a config of any other provider through {@link #transcription()}.
     */
    default Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModelByProvider() {
        return Map.of();
    }

    /** The model text-to-speech goes through, if this bundle has one. */
    default Optional<LlmSpeechModel> speech() {
        return Optional.empty();
    }

    /**
     * Speech models that serve only the providers they are keyed by, such as AssemblyAI: a text-to-speech
     * config of such a provider goes through its model here, a config of any other provider through
     * {@link #speech()}.
     */
    default Map<LlmModelProviderId, LlmSpeechModel> speechModelByProvider() {
        return Map.of();
    }

    /** Nothing to release unless an implementation holds something. */
    @Override
    default void close() {
    }
}

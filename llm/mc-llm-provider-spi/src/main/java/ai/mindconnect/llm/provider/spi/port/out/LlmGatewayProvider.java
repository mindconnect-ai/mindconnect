package ai.mindconnect.llm.provider.spi.port.out;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.llm.management.api.domain.LlmProvider;

/**
 * Hands out the chat gateway of each provider it serves, such as our standard
 * providers, or one's own. It may hold what its gateways share — an HTTP client
 * with its threads — and closes it in {@link #close()}; whoever it is given to
 * closes it when done.
 */
public interface LlmGatewayProvider extends AutoCloseable {

    /** The chat gateway of each provider served. */
    Map<LlmProvider, LlmGateway> chatGateway();

    /** The gateway embeddings go through, if this provider has one. */
    default Optional<EmbeddingGateway> embedding() {
        return Optional.empty();
    }

    /** The gateway transcriptions go through, if this provider has one. */
    default Optional<TranscriptionGateway> transcription() {
        return Optional.empty();
    }

    /** Nothing to release unless an implementation holds something. */
    @Override
    default void close() {
    }
}

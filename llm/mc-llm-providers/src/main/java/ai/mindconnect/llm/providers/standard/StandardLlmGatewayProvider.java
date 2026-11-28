package ai.mindconnect.llm.providers.standard;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.EmbeddingGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGatewayProvider;
import ai.mindconnect.llm.provider.spi.port.out.TranscriptionGateway;

/**
 * {@link LlmStandardProviders#create()} as the {@link java.util.ServiceLoader} finds it: what
 * an LLM runtime takes when the program names no provider, so a program with one model writes
 * {@code LlmRuntime.of(config)} and nothing about HTTP clients. The ServiceLoader needs a
 * constructor without arguments, which {@code LlmStandardProviders} does not have.
 */
public final class StandardLlmGatewayProvider implements LlmGatewayProvider {

    private final LlmStandardProviders providers;

    public StandardLlmGatewayProvider() {
        this.providers = LlmStandardProviders.create();
    }

    @Override
    public Map<LlmProvider, LlmGateway> chatGateway() {
        return providers.chatGateway();
    }

    @Override
    public Optional<EmbeddingGateway> embedding() {
        return providers.embedding();
    }

    @Override
    public Optional<TranscriptionGateway> transcription() {
        return providers.transcription();
    }

    @Override
    public void close() {
        providers.close();
    }
}

package ai.mindconnect.llm.gateway;

import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmTranscriptionGateway;

import java.util.List;

/**
 * The gateway as one piece for a library user: chat, embedding and transcription
 * routed by config name, the config and price services, and the model bundles
 * whose HTTP clients end when it is closed. {@code LlmRuntimeBuilder} of
 * {@code mc-llm-builder} puts it together with defaults for what the program
 * leaves out:
 *
 * <pre>{@code
 * try (LlmRuntime llm = new LlmRuntimeBuilder().config(LlmConfig.openAi("gpt-5.4-mini")).build()) {
 *     llm.chatGateway().chatStreaming(request, handler);
 * }
 * }</pre>
 *
 * <p>Closing the runtime closes the model bundles it was given, last given
 * first: their HTTP client, typically, whose threads would otherwise keep a
 * finished program alive.
 */
public final class LlmRuntime implements AutoCloseable {

    private final LlmChatGateway chat;
    private final LlmEmbeddingGateway embedding;
    private final LlmTranscriptionGateway transcription;
    private final LlmConfigService configService;
    private final LlmPriceService priceService;
    private final List<LlmModelBundle> toClose;

    /**
     * @param embedding     {@code null} when the runtime has no embedding model
     * @param transcription {@code null} when the runtime has no transcription model
     * @param toClose       the model bundles the runtime closes, in the order they were given
     */
    public LlmRuntime(LlmChatGateway chat, LlmEmbeddingGateway embedding, LlmTranscriptionGateway transcription,
                      LlmConfigService configService, LlmPriceService priceService, List<LlmModelBundle> toClose) {
        this.chat = chat;
        this.embedding = embedding;
        this.transcription = transcription;
        this.configService = configService;
        this.priceService = priceService;
        this.toClose = List.copyOf(toClose);
    }

    public LlmChatGateway chatGateway() {
        return chat;
    }

    /** @throws IllegalStateException if the runtime was made without an embedding model */
    public LlmEmbeddingGateway embeddingGateway() {
        if (embedding == null) throw new IllegalStateException("No embedding model was given to the runtime");
        return embedding;
    }

    /** @throws IllegalStateException if the runtime was made without a transcription model */
    public LlmTranscriptionGateway transcriptionGateway() {
        if (transcription == null) throw new IllegalStateException("No transcription model was given to the runtime");
        return transcription;
    }

    /** Saving and deleting configs, with their prices following their names. */
    public LlmConfigService configService() {
        return configService;
    }

    public LlmPriceService priceService() {
        return priceService;
    }

    /**
     * Closes the model bundles, last given first, each even when an earlier
     * one failed; the first failure is thrown, the others are added to it.
     */
    @Override
    public void close() {
        RuntimeException failure = null;
        for (int i = toClose.size() - 1; i >= 0; i--) {
            try {
                toClose.get(i).close();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = new IllegalStateException("Closing the LLM runtime failed", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }
}

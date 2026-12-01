package ai.mindconnect.llm.gateway;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;

import java.util.List;

/**
 * The gateways built over one or more model bundles, as one piece: chat, embedding
 * and transcription routed by config name, the config and price services, and the
 * model bundles, which it closes when it is closed, so their HTTP client's threads do
 * not keep a finished program alive. It is what a program without plugins holds;
 * {@code LlmGatewayBuilder} puts it together.
 */
public final class LlmGatewayBundle implements AutoCloseable {

    private final LlmChatGateway chat;
    private final LlmEmbeddingGateway embedding;
    private final LlmTranscriptionGateway transcription;
    private final LlmConfigService configService;
    private final LlmPriceService priceService;
    private final List<LlmModelBundle> toClose;

    /**
     * @param embedding     {@code null} when there is no embedding model
     * @param transcription {@code null} when there is no transcription model
     * @param toClose       the model bundles to close, in the order they were given
     */
    public LlmGatewayBundle(LlmChatGateway chat, LlmEmbeddingGateway embedding, LlmTranscriptionGateway transcription,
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

    /** @throws IllegalStateException if the bundle was made without an embedding model */
    @TestOnly
    public LlmEmbeddingGateway embeddingGateway() {
        if (embedding == null) throw new IllegalStateException("No embedding model was given to the LLM gateway bundle");
        return embedding;
    }

    /** @throws IllegalStateException if the bundle was made without a transcription model */
    public LlmTranscriptionGateway transcriptionGateway() {
        if (transcription == null) throw new IllegalStateException("No transcription model was given to the LLM gateway bundle");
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
                    failure = new IllegalStateException("Closing the LLM gateway bundle failed", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }
}

package ai.mindconnect.llm.gateway;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * The gateways and the management of their configs as one piece, over the plugin registry they were
 * installed in: chat, embedding, transcription and speech routed by config name, the config and price
 * services. Closing it closes the registry and then what the program handed it to close — the model
 * bundles, so their HTTP client's threads do not keep a finished program alive — each even when an
 * earlier one fails, and reports the first failure. It is what a program without a plugin runtime of its
 * own holds; {@code LlmGatewayBuilder} puts it together.
 */
public final class LlmGatewayBundle implements AutoCloseable {

    private final PluginRegistry registry;
    private final CloseableGroup closed;

    /**
     * @param registry where the {@code llm-configs} and {@code llm-gateway} plugins are installed
     * @param owned    closed after the registry, last given first
     */
    public LlmGatewayBundle(PluginRegistry registry, List<? extends AutoCloseable> owned) {
        this.registry = registry;
        List<AutoCloseable> members = new ArrayList<>(owned);
        members.add(registry::close);
        this.closed = new CloseableGroup("the LLM gateway bundle", members);
    }

    public LlmChatGateway chatGateway() {
        return registry.get(LlmChatGateway.class);
    }

    /** @throws IllegalStateException if the bundle was made without an embedding model */
    @TestOnly
    public LlmEmbeddingGateway embeddingGateway() {
        return registry.find(LlmEmbeddingGateway.class).orElseThrow(() -> new IllegalStateException(
                "No embedding model was given to the LLM gateway bundle"));
    }

    /** @throws IllegalStateException if the bundle was made without a transcription model */
    public LlmTranscriptionGateway transcriptionGateway() {
        return registry.find(LlmTranscriptionGateway.class).orElseThrow(() -> new IllegalStateException(
                "No transcription model was given to the LLM gateway bundle"));
    }

    /** @throws IllegalStateException if the bundle was made without a speech model */
    public LlmSpeechGateway speechGateway() {
        return registry.find(LlmSpeechGateway.class).orElseThrow(() -> new IllegalStateException(
                "No speech model was given to the LLM gateway bundle"));
    }

    /** Reading, saving and deleting configs, with their prices following their names. */
    public LlmConfigService configService() {
        return registry.get(LlmConfigService.class);
    }

    public LlmPriceService priceService() {
        return registry.get(LlmPriceService.class);
    }

    @Override
    public void close() {
        closed.close();
    }
}

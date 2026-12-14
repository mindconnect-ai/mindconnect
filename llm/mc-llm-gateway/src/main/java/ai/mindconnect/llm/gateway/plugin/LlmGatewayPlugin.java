package ai.mindconnect.llm.gateway.plugin;

import ai.mindconnect.llm.gateway.configtest.DefaultLlmConfigTestService;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmSpeechGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM gateways of an installation, over the configurations the {@code llm-configs} plugin keeps: a
 * chat model per provider family behind one chat that routes by the configuration's name, embeddings,
 * transcription and speech where the model bundle has them, each config resolved by the registry's
 * {@link SecretResolver} right before a call; and the {@link LlmConfigTestService} over whichever of them the
 * registry has.
 *
 * <p>The models come from the given model bundle, such as {@code StandardLlmModelBundle.create()}: which
 * HTTP client they speak through is the bundle's business, not the runtime's. The plugin closes the
 * bundle when it is closed.
 */
public final class LlmGatewayPlugin implements Plugin {

    /** Where the chat, embedding, transcription and speech models come from: the registry's, taken on install. */
    private LlmModelBundle modelBundle;

    @Override
    public String name() {
        return "llm-gateway";
    }

    @Override
    public void install(PluginRegistry registry) {
        // Taken now: whether there are embeddings, transcription and speech decides what is provided.
        modelBundle = registry.find(LlmModelBundle.class).orElseThrow(() -> new IllegalStateException(
                "LlmGatewayPlugin needs an LlmModelBundle provided before it is installed, such as StandardLlmModelBundle.create()"));
        registry.provide(DefaultLlmChatGateway.class, () -> new DefaultLlmChatGateway(
                registry.get(LlmConfigRepository.class), modelBundle.chatModel(), registry.get(SecretResolver.class)));
        registry.provide(LlmChatGateway.class, () -> registry.get(DefaultLlmChatGateway.class));
        modelBundle.embedding().ifPresent(embedding -> {
            registry.provide(LlmEmbeddingModel.class, () -> embedding);
            registry.provide(LlmEmbeddingGateway.class, () -> new DefaultLlmEmbeddingGateway(
                    registry.get(LlmConfigRepository.class), embedding, registry.get(SecretResolver.class)));
        });
        modelBundle.transcription().ifPresent(transcription ->
                registry.provide(LlmTranscriptionModel.class, () -> transcription));
        if (modelBundle.transcription().isPresent() || !modelBundle.transcriptionModelByProvider().isEmpty()) {
            registry.provide(LlmTranscriptionGateway.class, () -> new DefaultLlmTranscriptionGateway(
                    registry.get(LlmConfigRepository.class), modelBundle.transcription().orElse(null),
                    modelBundle.transcriptionModelByProvider(), registry.get(SecretResolver.class)));
        }
        if (modelBundle.speech().isPresent() || !modelBundle.speechModelByProvider().isEmpty()) {
            registry.provide(LlmSpeechGateway.class, () -> new DefaultLlmSpeechGateway(
                    registry.get(LlmConfigRepository.class), modelBundle.speech().orElse(null),
                    modelBundle.speechModelByProvider(), registry.get(SecretResolver.class)));
        }
        registry.provide(LlmConfigTestService.class, () -> new DefaultLlmConfigTestService(
                registry.get(LlmChatGateway.class), registry.find(LlmEmbeddingGateway.class),
                registry.find(LlmTranscriptionGateway.class), registry.find(LlmSpeechGateway.class)));
    }

    @Override
    public void close() {
        if (modelBundle != null) {
            modelBundle.close();
        }
    }
}

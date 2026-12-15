package ai.mindconnect.llm.gateway.plugin;

import java.util.Set;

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
import ai.mindconnect.plugin.RegistryHook;

/**
 * The LLM gateways of an installation, over the configurations the {@code llm-configs} plugin keeps: a
 * chat model per provider family behind one chat that routes by the configuration's name, embeddings,
 * transcription and speech where the model bundle has them, each config resolved by the registry's
 * {@link SecretResolver} right before a call; and the {@link LlmConfigTestService} over whichever of them the
 * registry has. The chat is a default: a plugin that provides its own {@link LlmChatGateway} replaces it.
 *
 * <p>The models come from the given model bundle, such as {@code StandardLlmModelBundle.create()}: which
 * HTTP client they speak through is the bundle's business, not the runtime's. The plugin closes the
 * bundle when it is closed.
 */
public final class LlmGatewayPlugin implements Plugin {

    /** Where the chat, embedding, transcription and speech models come from: the registry's, taken when first needed. */
    private LlmModelBundle modelBundle;

    @Override
    public String name() {
        return "llm-gateway";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(LlmModelBundle.class);
    }

    /**
     * Every gateway is offered; one whose model the bundle lacks — embeddings, transcription, speech — is made
     * as nothing, so the registry has none of it.
     */
    @Override
    public void install(PluginRegistry registry) {
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        registry.provide(DefaultLlmChatGateway.class, () -> new DefaultLlmChatGateway(
                registry.get(LlmConfigRepository.class), modelBundle(registry).chatModel(), registry.get(SecretResolver.class)));
        // A default: the one seam a host or a test speaks to its own model through.
        registry.provideDefault(LlmChatGateway.class, () -> registry.get(DefaultLlmChatGateway.class));
        registry.provide(LlmEmbeddingModel.class, () -> modelBundle(registry).embedding().orElse(null));
        registry.provide(LlmEmbeddingGateway.class, () -> registry.find(LlmEmbeddingModel.class)
                .map(embedding -> new DefaultLlmEmbeddingGateway(registry.get(LlmConfigRepository.class), embedding,
                        registry.get(SecretResolver.class)))
                .orElse(null));
        registry.provide(LlmTranscriptionModel.class, () -> modelBundle(registry).transcription().orElse(null));
        registry.provide(LlmTranscriptionGateway.class, () -> {
            LlmModelBundle bundle = modelBundle(registry);
            return bundle.transcription().isEmpty() && bundle.transcriptionModelByProvider().isEmpty() ? null
                    : new DefaultLlmTranscriptionGateway(registry.get(LlmConfigRepository.class),
                            bundle.transcription().orElse(null), bundle.transcriptionModelByProvider(),
                            registry.get(SecretResolver.class));
        });
        registry.provide(LlmSpeechGateway.class, () -> {
            LlmModelBundle bundle = modelBundle(registry);
            return bundle.speech().isEmpty() && bundle.speechModelByProvider().isEmpty() ? null
                    : new DefaultLlmSpeechGateway(registry.get(LlmConfigRepository.class), bundle.speech().orElse(null),
                            bundle.speechModelByProvider(), registry.get(SecretResolver.class));
        });
        registry.provide(LlmConfigTestService.class, () -> new DefaultLlmConfigTestService(
                registry.get(LlmChatGateway.class), registry.find(LlmEmbeddingGateway.class),
                registry.find(LlmTranscriptionGateway.class), registry.find(LlmSpeechGateway.class)));
    }

    private synchronized LlmModelBundle modelBundle(PluginRegistry registry) {
        if (modelBundle == null) {
            modelBundle = registry.get(LlmModelBundle.class);
        }
        return modelBundle;
    }

    private synchronized void close() {
        if (modelBundle != null) {
            modelBundle.close();
        }
    }
}

package ai.mindconnect.agent.plugin.llm;

import java.util.ArrayList;
import ai.mindconnect.plugin.Setting;
import java.util.Comparator;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.llm.LlmCallTraceListener;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.env.EnvVarSource;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.api.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.api.port.in.LlmTranscriptionGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The models of an installation: the stored LLM configurations, a chat model
 * per provider family behind one chat that routes by the configuration's
 * name, embeddings, transcription — and the runtime's model on top of them.
 * Every provider call goes to the trace listener management installs, if any.
 *
 * <p>The models come from the given model bundle, such as
 * {@code LlmStandardModelBundle.create()}: which HTTP client they speak through
 * is the bundle's business, not the runtime's. The plugin closes the
 * bundle when it is closed.
 */
public final class LlmPlugin implements Plugin {

    /** The key credentials are kept encrypted with; blank keeps them plain. */
    public static final Setting<String> ENCRYPTION_KEY = Setting.text("encryption.secret-key",
            "the key credentials are kept encrypted with, 16, 24 or 32 characters; blank keeps them plain")
            .defaultsTo("");

    /** Where the chat, embedding and transcription models come from: the registry's, taken on install. */
    private LlmModelBundle modelBundle;

    @Override
    public String name() {
        return "llm";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ENCRYPTION_KEY);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Taken now: whether there are embeddings and transcription decides what is provided.
        modelBundle = registry.find(LlmModelBundle.class).orElseThrow(() -> new IllegalStateException(
                "LlmPlugin needs an LlmModelBundle provided before it is installed, such as LlmStandardModelBundle.create()"));
        String encryptionKey = blankToNull(registry.setting(ENCRYPTION_KEY));
        EncryptionHelper encryption = new EncryptionHelper(encryptionKey);
        if (encryptionKey != null) {
            // Its presence is what makes the store keep credentials encrypted.
            registry.provide(EncryptionHelper.class, () -> encryption);
        }
        // A resolver of the host's own wins; else the sources the plugins contribute, then the process environment.
        registry.provideDefault(EnvVarResolver.class, () -> contributed(registry));
        registry.provide(LlmConfigResolver.class, () -> new LlmConfigResolver(registry.get(EnvVarResolver.class),
                encryption));
        registry.provide(DefaultLlmChatGateway.class, () -> new DefaultLlmChatGateway(
                registry.get(LlmConfigRepository.class), modelBundle.chatModel(), registry.get(LlmConfigResolver.class)));
        registry.provide(LlmChatGateway.class, () -> registry.get(DefaultLlmChatGateway.class));
        modelBundle.embedding().ifPresent(embedding -> {
            registry.provide(LlmEmbeddingModel.class, () -> embedding);
            registry.provide(LlmEmbeddingGateway.class, () -> new DefaultLlmEmbeddingGateway(
                    registry.get(LlmConfigRepository.class), embedding, registry.get(LlmConfigResolver.class)));
        });
        modelBundle.transcription().ifPresent(transcription -> {
            registry.provide(LlmTranscriptionModel.class, () -> transcription);
            registry.provide(LlmTranscriptionGateway.class, () -> new DefaultLlmTranscriptionGateway(
                    registry.get(LlmConfigRepository.class), transcription, registry.get(LlmConfigResolver.class)));
        });

        // Resolved: an alias carries neither a context window nor what the model reads.
        LlmGatewayModelPlugin.provideModelGateway(registry, () -> registry.get(LlmChatGateway.class),
                // Management traces the calls where it is installed; nobody listens otherwise.
                () -> registry.find(LlmCallTraceListener.class).orElse(LlmCallTraceListener.NONE),
                model -> registry.get(LlmConfigRepository.class).findResolvedByName(model));
    }

    @Override
    public void close() {
        modelBundle.close();
    }

    /** The personal sources first, then the shared ones as contributed, the process environment last. */
    private static EnvVarResolver contributed(PluginRegistry registry) {
        List<EnvVarResolver> sources = new ArrayList<>(registry.all(EnvVarSource.class).stream()
                .map(source -> source.resolver().get())
                .sorted(Comparator.comparing(source -> !source.personal()))
                .toList());
        sources.add(EnvVarResolver.system());
        return EnvVarResolver.chain(sources);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}

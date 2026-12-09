package ai.mindconnect.llm.gateway;

import java.util.ArrayList;
import ai.mindconnect.plugin.Setting;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.env.EnvVarSource;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM gateways of an installation, over the stored LLM configurations: a
 * chat model per provider family behind one chat that routes by the
 * configuration's name, embeddings and transcription where the model bundle
 * has them. A configuration's {@code ${VAR}} resolves through the sources the
 * plugins contribute and the process variables {@link #ALLOWED_VARIABLES} lists; with a key,
 * its credentials are kept encrypted.
 *
 * <p>The models come from the given model bundle, such as
 * {@code LlmStandardModelBundle.create()}: which HTTP client they speak through
 * is the bundle's business, not the runtime's. The plugin closes the
 * bundle when it is closed.
 */
public final class LlmGatewayPlugin implements Plugin {

    /** The key credentials are kept encrypted with; blank keeps them plain. */
    public static final Setting<String> ENCRYPTION_KEY = Setting.text("encryption.secret-key",
            "the key credentials are kept encrypted with, 16, 24 or 32 characters; blank keeps them plain")
            .defaultsTo("").asSecret();

    /**
     * The variables of the process a {@code ${VAR}} may read, comma-separated. The configs and
     * workflows a namespace writes resolve their placeholders here, so whatever is listed can be
     * read by anyone who may write one; the database password and the encryption key must never be.
     * By default the names the bundled LLM configs refer to; a namespace's and a user's own
     * variables are read whatever this says. {@code *} allows every variable: for an installation
     * one person uses alone.
     */
    public static final Setting<List<String>> ALLOWED_VARIABLES = Setting.list("environment.allowed-variables",
            "the process environment variables a ${VAR} in a config or workflow may read, comma-separated")
            .defaultsTo(List.of("OPENAI_API_KEY", "OPENAI_MODEL", "OPENAI_EMBEDDING_MODEL",
                    "ANTHROPIC_API_KEY", "CLAUDE_MODEL", "CLAUDE_HAIKU_MODEL",
                    "GEMINI_API_KEY", "GEMINI_MODEL", "GEMMA_MODEL",
                    "AZURE_OPENAI_API_KEY", "AZURE_OPENAI_ENDPOINT", "AZURE_OPENAI_DEPLOYMENT",
                    "LM_STUDIO_BASE_URL", "EMBEDDING_BASE_URL", "EMBEDDING_MODEL",
                    "SPEECH_TO_TEXT_BASE_URL", "SPEECH_TO_TEXT_MODEL"));

    /** In {@link #ALLOWED_VARIABLES}: every variable of the process. */
    public static final String EVERY_VARIABLE = "*";

    /** Where the chat, embedding and transcription models come from: the registry's, taken on install. */
    private LlmModelBundle modelBundle;

    @Override
    public String name() {
        return "llm-gateway";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ENCRYPTION_KEY, ALLOWED_VARIABLES);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Taken now: whether there are embeddings and transcription decides what is provided.
        modelBundle = registry.find(LlmModelBundle.class).orElseThrow(() -> new IllegalStateException(
                "LlmGatewayPlugin needs an LlmModelBundle provided before it is installed, such as LlmStandardModelBundle.create()"));
        String encryptionKey = blankToNull(registry.setting(ENCRYPTION_KEY));
        EncryptionHelper encryption = new EncryptionHelper(encryptionKey);
        if (encryptionKey != null) {
            // Its presence is what makes the store keep credentials encrypted.
            registry.provide(EncryptionHelper.class, () -> encryption);
        }
        // A resolver of the host's own wins; else the sources the plugins contribute, then what the
        // operator allows of the process environment.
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

    }

    @Override
    public void close() {
        modelBundle.close();
    }

    /** The personal sources first, then the shared ones as contributed, the allowed process variables last. */
    private static EnvVarResolver contributed(PluginRegistry registry) {
        List<EnvVarResolver> sources = new ArrayList<>(registry.all(EnvVarSource.class).stream()
                .map(source -> source.resolver().get())
                .sorted(Comparator.comparing(source -> !source.personal()))
                .toList());
        sources.add(processVariables(registry.setting(ALLOWED_VARIABLES)));
        return EnvVarResolver.chain(sources);
    }

    /**
     * What a placeholder may read of the process environment: the listed names, or all of it for
     * {@code *}. Public for a host that wires the gateway without this plugin.
     */
    public static EnvVarResolver processVariables(List<String> allowed) {
        return allowed.contains(EVERY_VARIABLE) ? EnvVarResolver.system() : EnvVarResolver.system().allowing(Set.copyOf(allowed));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}

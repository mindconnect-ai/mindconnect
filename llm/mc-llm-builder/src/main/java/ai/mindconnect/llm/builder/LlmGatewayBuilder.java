package ai.mindconnect.llm.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.sql.DataSource;

import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.gateway.plugin.LlmGatewayPlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.scope.TenantScope;

/**
 * Puts an {@link LlmGatewayBundle} together from what the program names, with defaults for the
 * rest: configs and prices in memory for the {@code local} namespace, secrets from the
 * process environment, and our models when {@code mc-llm-model-standard} is on the class
 * path and no other model was given.
 *
 * <pre>{@code
 * LlmConfig config = LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
 *         .withApiKey(System.getenv("OPENAI_API_KEY"));
 * try (LlmGatewayBundle llm = new LlmGatewayBuilder().config(config).build()) {
 *     llm.chatGateway().chatStreaming(request, handler);
 * }
 * }</pre>
 *
 * <p>It installs the plugins every other host installs — {@code llm-configs}, the store plugin the
 * persistence names, {@code llm-gateway} — in a plugin registry of its own, which the bundle closes.
 * Where the configs are kept is the {@code PersistenceSetting} of {@code llm-configs}, set here by
 * {@link #configDirectory} or {@link #dataSource}. The adapters that bring foreign jars are optional
 * dependencies of this module: our models, the file and the Postgres stores. A method that needs one
 * fails at once, naming the artifact to add, when the program did not add it.
 */
public final class LlmGatewayBuilder {

    static final OptionalModule STANDARD_MODEL = OptionalModule.ours("mc-llm-model-standard",
            "ai.mindconnect.llm.model.standard.bundle.StandardLlmModelBundle");
    private static final OptionalModule FILE_STORE = OptionalModule.ours("mc-llm-management-file",
            "ai.mindconnect.llm.management.adapter.file.plugin.FileLlmConfigPlugin");
    private static final OptionalModule PG_STORE = OptionalModule.ours("mc-llm-management-pg",
            "ai.mindconnect.llm.management.adapter.pg.plugin.PgLlmConfigPlugin");
    private static final OptionalModule LLM_JSON = OptionalModule.ours("mc-llm-jackson",
            "ai.mindconnect.llm.jackson.LlmJsonPlugin");
    private static final OptionalModule JSON = OptionalModule.ours("mc-jackson-plugin",
            "ai.mindconnect.jackson.plugin.JacksonPlugin");

    /** The key of the persistence of the configs and prices: {@code persistence.llm-configs.kind}. */
    private static final String PERSISTENCE = "persistence." + LlmConfigPlugin.STORE + ".kind";

    private final Map<LlmModelProviderId, LlmChatModel> chatModels = new LinkedHashMap<>();
    private final Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels = new LinkedHashMap<>();
    private final Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels = new LinkedHashMap<>();
    private final Map<LlmModelProviderId, LlmSpeechModel> speechModels = new LinkedHashMap<>();
    private final List<LlmModelBundle> modelBundles = new ArrayList<>();
    private final List<LlmConfig> configs = new ArrayList<>();
    /** Only what a plugin installed here reads: in memory, the default, no store plugin reads a persistence. */
    private final Map<String, String> settings = new LinkedHashMap<>();
    private final List<Consumer<PluginRegistry>> settingValues = new ArrayList<>();
    private LlmConfigRepository configRepository;
    private LlmPriceRepository priceRepository;
    private DataSource dataSource;
    private SecretResolver secretResolver;
    private TenantScope scope = TenantScope.local();

    /**
     * Configs kept in memory, the program's whole store of them: configs from
     * {@code LlmConfig.of(…)} of any provider, an alias. Not together with another store of configs.
     */
    public LlmGatewayBuilder config(LlmConfig... config) {
        this.configs.addAll(List.of(config));
        return this;
    }

    /**
     * Where the models come from, such as {@code StandardLlmModelBundle.create()} and
     * {@code AssemblyAiModelBundle.create()}; the gateway bundle closes each when it is closed. A later one wins for a provider an earlier one
     * also serves.
     */
    public LlmGatewayBuilder modelBundle(LlmModelBundle... bundle) {
        for (LlmModelBundle given : bundle) {
            chatModels.putAll(given.chatModels());
            embeddingModels.putAll(given.embeddingModels());
            transcriptionModels.putAll(given.transcriptionModels());
            speechModels.putAll(given.speechModels());
            modelBundles.add(given);
        }
        return this;
    }

    /**
     * Our models, from {@code mc-llm-model-standard}, on an HTTP client of their own that the
     * gateway bundle closes. {@link #build} takes them by itself when no other model was given; this
     * says so explicitly and fails at once when the module is missing.
     */
    public LlmGatewayBuilder standardModelBundle() {
        STANDARD_MODEL.require("standardModelBundle()");
        return modelBundle(StandardModelBundleFactory.create());
    }

    /** The chat model for one provider, with nothing to close; a config whose provider has none fails on call. */
    public LlmGatewayBuilder chatModel(LlmModelProvider provider, LlmChatModel chatModel) {
        chatModels.put(new LlmModelProviderId(provider.id()), chatModel);
        return this;
    }

    /** The embedding model for one provider, with nothing to close. */
    public LlmGatewayBuilder embeddingModel(LlmModelProvider provider, LlmEmbeddingModel embeddingModel) {
        embeddingModels.put(new LlmModelProviderId(provider.id()), embeddingModel);
        return this;
    }

    /** The transcription model for one provider, with nothing to close. */
    public LlmGatewayBuilder transcriptionModel(LlmModelProvider provider, LlmTranscriptionModel transcriptionModel) {
        transcriptionModels.put(new LlmModelProviderId(provider.id()), transcriptionModel);
        return this;
    }

    /** The speech model for one provider, with nothing to close. */
    public LlmGatewayBuilder speechModel(LlmModelProvider provider, LlmSpeechModel speechModel) {
        speechModels.put(new LlmModelProviderId(provider.id()), speechModel);
        return this;
    }

    /** Where configs are kept, such as {@code InMemoryLlmConfigRepository.of(config, ...)}; memory by default. */
    public LlmGatewayBuilder configRepository(LlmConfigRepository repository) {
        this.configRepository = repository;
        return this;
    }

    /** Where prices are kept, in place of memory. */
    public LlmGatewayBuilder priceRepository(LlmPriceRepository repository) {
        this.priceRepository = repository;
        return this;
    }

    /**
     * Configs and prices as JSON files below {@code directory}, one directory per namespace;
     * needs {@code mc-llm-management-file}, {@code mc-llm-jackson} and {@code mc-jackson-plugin}.
     */
    public LlmGatewayBuilder configDirectory(Path directory) {
        for (OptionalModule module : List.of(FILE_STORE, LLM_JSON, JSON)) {
            module.require("configDirectory(Path)");
        }
        settings.put(PERSISTENCE, "file");
        settings.put(SharedSetting.DATA_DIRECTORY.key(), directory.toString());
        return this;
    }

    /**
     * Configs and prices in the Postgres database of {@code dataSource}, their tables created
     * when missing; needs {@code mc-llm-management-pg}, {@code mc-llm-jackson} and {@code mc-jackson-plugin}.
     */
    public LlmGatewayBuilder dataSource(DataSource dataSource) {
        for (OptionalModule module : List.of(PG_STORE, LLM_JSON, JSON)) {
            module.require("dataSource(DataSource)");
        }
        settings.put(PERSISTENCE, "postgres");
        this.dataSource = dataSource;
        return this;
    }

    /** The namespace configs and prices are kept in, asked on every call; {@code local} unless said otherwise. */
    public LlmGatewayBuilder scope(TenantScope scope) {
        this.scope = scope;
        return this;
    }

    /** How a config's placeholders and keys resolve, in place of the process environment. */
    public LlmGatewayBuilder secretResolver(SecretResolver resolver) {
        this.secretResolver = resolver;
        return this;
    }

    /** A setting of one of the plugins, such as {@code LlmConfigPlugin.ENCRYPTION_KEY}. */
    public <T> LlmGatewayBuilder setting(Setting<T> setting, T value) {
        settingValues.add(registry -> registry.set(setting, value));
        return this;
    }

    /** @throws IllegalStateException when configs in memory were given together with another store of configs */
    public LlmGatewayBundle build() {
        if (!configs.isEmpty() && (configRepository != null || settings.containsKey(PERSISTENCE))) {
            throw new IllegalStateException("config(...) keeps configs in memory; with another store of configs, "
                    + "save them through configService() instead");
        }
        if (modelBundles.isEmpty() && chatModels.isEmpty() && embeddingModels.isEmpty() && transcriptionModels.isEmpty()
                && speechModels.isEmpty() && STANDARD_MODEL.isPresent()) {
            modelBundle(StandardModelBundleFactory.create());
        }
        PluginRegistry registry = new DefaultPluginRegistry();
        Map<String, String> source = Map.copyOf(settings);
        registry.provide(SettingSource.class, () -> SettingSource.of(source));
        settingValues.forEach(value -> value.accept(registry));
        registry.add(Plugin.of("llm-gateway-builder", new GivenParts(
                new GivenModelBundle(chatModels, embeddingModels, transcriptionModels, speechModels),
                scope, secretResolver, dataSource, configRepository, priceRepository, List.copyOf(configs))));
        switch (settings.getOrDefault(PERSISTENCE, "memory")) {
            case "file" -> StorePlugins.file().forEach(registry::add);
            case "postgres" -> StorePlugins.postgres().forEach(registry::add);
            default -> { }
        }
        registry.add(new LlmConfigPlugin());
        registry.add(new LlmGatewayPlugin());
        registry.start();
        return new LlmGatewayBundle(registry, modelBundles);
    }
}

package ai.mindconnect.llm.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.builder.pg.PgLlmRepositorySetup;
import ai.mindconnect.llm.gateway.LlmGatewayBundle;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmTranscriptionGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

/**
 * Puts an {@link LlmGatewayBundle} together from what the program names, with defaults for the
 * rest: configs and prices in memory for the {@code local} namespace, secrets from the
 * process environment, and our models when {@code mc-llm-model-standard} is on the class
 * path and no other model was given.
 *
 * <pre>{@code
 * LlmConfig config = LlmConfig.builder()
 *         .provider(StandardLlmModelProvider.OPENAI)
 *         .model("gpt-6-luna")
 *         .apiKey(System.getenv("OPENAI_API_KEY"))
 *         .build();
 * try (LlmGatewayBundle llm = new LlmGatewayBuilder().config(config).build()) {
 *     llm.chatGateway().chatStreaming(request, handler);
 * }
 * }</pre>
 *
 * <p>The adapters that bring foreign jars are optional dependencies of this module: our
 * models, the file and the Postgres repositories. A method that needs one fails at once,
 * naming the artifact to add, when the program did not add it.
 */
public final class LlmGatewayBuilder {

    static final OptionalModule STANDARD_MODEL = OptionalModule.ours("mc-llm-model-standard",
            "ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle");
    private static final OptionalModule FILE_REPOSITORY = OptionalModule.ours("mc-llm-management-file",
            "ai.mindconnect.llm.adapter.file.FileLlmRepositoryFactory");
    private static final OptionalModule PG_REPOSITORY = OptionalModule.ours("mc-llm-management-pg",
            "ai.mindconnect.llm.adapter.pg.PgLlmRepositoryFactory");
    private static final OptionalModule LLM_JSON = OptionalModule.ours("mc-llm-jackson",
            "ai.mindconnect.llm.jackson.LlmJsonModule");
    private static final OptionalModule JSON = OptionalModule.ours("mc-jackson",
            "ai.mindconnect.jackson.JsonMapperFactory");
    private static final OptionalModule JSON_TIME = new OptionalModule(
            "com.fasterxml.jackson.datatype:jackson-datatype-jsr310",
            "com.fasterxml.jackson.datatype.jsr310.JavaTimeModule");

    private final Map<LlmModelProviderId, LlmChatModel> chatModelByProvider = new LinkedHashMap<>();
    private final List<LlmModelBundle> modelBundle = new ArrayList<>();
    private final List<LlmConfig> configs = new ArrayList<>();
    private LlmEmbeddingModel embedding;
    private LlmTranscriptionModel transcription;
    private LlmConfigRepository configRepository;
    private LlmPriceRepository priceRepository;
    private LlmRepositoryFactory repositoryFactory;
    private SecretResolver secretResolver = LlmConfigResolver::resolved;
    private LlmScopeSupplier scope = LlmScopeSupplier.local();

    /**
     * Configs kept in memory, the program's whole store of them: configs from
     * {@code LlmConfig.builder()} of any provider, an alias. Not together with another repository of configs.
     */
    public LlmGatewayBuilder config(LlmConfig... config) {
        this.configs.addAll(List.of(config));
        return this;
    }

    /**
     * Where the chat models come from, such as {@code LlmStandardModelBundle.create()}; the
     * gateway bundle closes each when it is closed. A later one wins for a provider an earlier one
     * also serves.
     */
    public LlmGatewayBuilder modelBundle(LlmModelBundle... bundle) {
        for (LlmModelBundle given : bundle) {
            chatModelByProvider.putAll(given.chatModel());
            modelBundle.add(given);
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
        chatModelByProvider.put(provider.providerId(), chatModel);
        return this;
    }

    public LlmGatewayBuilder embedding(LlmEmbeddingModel embeddingModel) {
        this.embedding = embeddingModel;
        return this;
    }

    public LlmGatewayBuilder transcription(LlmTranscriptionModel transcriptionModel) {
        this.transcription = transcriptionModel;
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
     * needs {@code mc-llm-management-file}, {@code mc-llm-jackson}, {@code mc-jackson} and
     * {@code jackson-datatype-jsr310}.
     */
    public LlmGatewayBuilder configDirectory(Path directory) {
        for (OptionalModule module : List.of(FILE_REPOSITORY, LLM_JSON, JSON, JSON_TIME)) {
            module.require("configDirectory(Path)");
        }
        this.repositoryFactory = FileLlmRepositorySetup.create(directory, scope);
        return this;
    }

    /**
     * Configs and prices in the Postgres database of {@code dataSource}, their tables created
     * when missing; needs {@code mc-llm-management-pg} and {@code mc-llm-jackson}.
     */
    public LlmGatewayBuilder dataSource(DataSource dataSource) {
        for (OptionalModule module : List.of(PG_REPOSITORY, LLM_JSON, JSON_TIME)) {
            module.require("dataSource(DataSource)");
        }
        this.repositoryFactory = PgLlmRepositorySetup.create(dataSource, scope);
        return this;
    }

    /**
     * The namespace configs and prices are kept in, asked on every call; {@code local} unless
     * said otherwise. Name it before {@link #configDirectory} or {@link #dataSource}.
     */
    public LlmGatewayBuilder scope(LlmScopeSupplier scope) {
        this.scope = scope;
        return this;
    }

    /** How a config's placeholders and keys resolve, in place of the process environment. */
    public LlmGatewayBuilder secretResolver(SecretResolver resolver) {
        this.secretResolver = resolver;
        return this;
    }

    /** @throws IllegalStateException when configs in memory were given together with another repository of configs */
    public LlmGatewayBundle build() {
        if (!configs.isEmpty() && (configRepository != null || repositoryFactory != null)) {
            throw new IllegalStateException("config(...) keeps configs in memory; with another repository of configs, "
                    + "save them through configService() instead");
        }
        if (modelBundle.isEmpty() && chatModelByProvider.isEmpty() && STANDARD_MODEL.isPresent()) {
            modelBundle(StandardModelBundleFactory.create());
        }
        LlmConfigRepository llmConfigRepository = configRepository != null ? configRepository
                : repositoryFactory != null ? repositoryFactory.llmConfigRepository() : memory();
        LlmPriceRepository llmPriceRepository = priceRepository != null ? priceRepository
                : repositoryFactory != null ? repositoryFactory.llmPriceRepository() : new InMemoryLlmPriceRepository(scope);
        LlmPriceService priceService = new LlmPriceService(llmPriceRepository, llmConfigRepository);
        return new LlmGatewayBundle(
                new DefaultLlmChatGateway(llmConfigRepository, chatModelByProvider, secretResolver),
                embedding == null ? null : new DefaultLlmEmbeddingGateway(llmConfigRepository, embedding, secretResolver),
                transcription == null ? null : new DefaultLlmTranscriptionGateway(llmConfigRepository, transcription, secretResolver),
                new LlmConfigService(llmConfigRepository, priceService), priceService, modelBundle);
    }

    private LlmConfigRepository memory() {
        InMemoryLlmConfigRepository memory = new InMemoryLlmConfigRepository(scope);
        configs.forEach(memory::save);
        return memory;
    }
}

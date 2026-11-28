package ai.mindconnect.llm.gateway;

import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.gateway.service.DefaultLlmGatewayRegistry;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import ai.mindconnect.llm.gateway.service.RoutingLlmChatService;
import ai.mindconnect.llm.gateway.service.RoutingLlmEmbeddingService;
import ai.mindconnect.llm.gateway.service.RoutingLlmTranscriptionService;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.api.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import ai.mindconnect.llm.management.api.port.out.SecretResolver;
import ai.mindconnect.llm.provider.spi.port.out.EmbeddingGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGatewayProvider;
import ai.mindconnect.llm.provider.spi.port.out.TranscriptionGateway;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;
import ai.mindconnect.llm.runtime.api.port.in.LlmEmbedding;
import ai.mindconnect.llm.runtime.api.port.in.LlmTranscription;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * The gateway assembled for a library user, who names providers and the store of configs
 * and leaves the rest to defaults instead of wiring the services by hand: the
 * stores in memory for the {@code local} namespace, and secrets resolved from
 * the process environment.
 *
 * <pre>{@code
 * try (LlmRuntime llm = LlmRuntime.builder()
 *         .gatewayProvider(LlmStandardProviders.create())
 *         .configRepository(InMemoryLlmConfigRepository.of(
 *                 LlmConfig.openAi("openai-mini", "gpt-5.4-mini", "${OPENAI_API_KEY}")))
 *         .build()) {
 *     llm.chat().chatStreaming(request, handler);
 * }
 * }</pre>
 *
 * <p>Closing the runtime closes the gateway providers it was given, last given
 * first: their HTTP client, typically, whose threads would otherwise keep a
 * finished program alive.
 */
public final class LlmRuntime implements AutoCloseable {

    private final LlmChatService chat;
    private final LlmEmbedding embedding;
    private final LlmTranscription transcription;
    private final LlmConfigService configService;
    private final LlmPriceService priceService;
    private final List<LlmGatewayProvider> toClose;

    private LlmRuntime(Builder builder) {
        LlmConfigRepository configRepository = builder.configRepository != null
                ? builder.configRepository : new InMemoryLlmConfigRepository(LlmScopeSupplier.local());
        LlmPriceRepository priceRepository = builder.priceRepository != null
                ? builder.priceRepository : new InMemoryLlmPriceRepository(LlmScopeSupplier.local());
        SecretResolver secrets = builder.secretResolver != null ? builder.secretResolver : LlmConfigResolver::resolved;
        this.toClose = List.copyOf(builder.gatewayProvider);
        this.priceService = new LlmPriceService(priceRepository, configRepository);
        this.configService = new LlmConfigService(configRepository, priceService);
        this.chat = new RoutingLlmChatService(configRepository, new DefaultLlmGatewayRegistry(builder.chatGateway),
                secrets);
        this.embedding = builder.embedding == null ? null
                : new RoutingLlmEmbeddingService(configRepository, builder.embedding, secrets);
        this.transcription = builder.transcription == null ? null
                : new RoutingLlmTranscriptionService(configRepository, builder.transcription, secrets);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * The runtime of a program with one model: {@code config} in memory, the gateway providers
     * found on the classpath (with {@code mc-llm-providers}, ours). The same for any provider's
     * config: {@code LlmRuntime.of(LlmConfig.openAi("gpt-5.4-mini"))}, {@code LlmRuntime.of(LlmConfig.claude(…))}.
     */
    public static LlmRuntime of(LlmConfig config) {
        return builder().configRepository(InMemoryLlmConfigRepository.of(config)).build();
    }

    public LlmChatService chat() {
        return chat;
    }

    /** @throws IllegalStateException if the builder got no embedding gateway */
    public LlmEmbedding embedding() {
        if (embedding == null) throw new IllegalStateException("No embedding gateway was given to the builder");
        return embedding;
    }

    /** @throws IllegalStateException if the builder got no transcription gateway */
    public LlmTranscription transcription() {
        if (transcription == null) throw new IllegalStateException("No transcription gateway was given to the builder");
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
     * Closes the gateway providers, last given first, each even when an earlier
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

    /** Collects what differs from the defaults; {@link #build} assembles it. */
    public static final class Builder {

        private final Map<LlmProvider, LlmGateway> chatGateway = new LinkedHashMap<>();
        private final List<LlmGatewayProvider> gatewayProvider = new ArrayList<>();
        private EmbeddingGateway embedding;
        private TranscriptionGateway transcription;
        private LlmConfigRepository configRepository;
        private LlmPriceRepository priceRepository;
        private SecretResolver secretResolver;

        private Builder() {
        }

        /**
         * Where the chat gateways come from, such as {@code LlmStandardProviders.create()};
         * the runtime closes each when it is closed. A later one wins for a provider an
         * earlier one also serves. Without any, and without a {@link #chatGateway}, the runtime
         * takes the providers registered for the {@link ServiceLoader} on the classpath.
         */
        public Builder gatewayProvider(LlmGatewayProvider... providers) {
            for (LlmGatewayProvider provider : providers) {
                chatGateway.putAll(provider.chatGateway());
                gatewayProvider.add(provider);
            }
            return this;
        }

        /** The chat gateway for one provider, with nothing to close; a config whose provider has none fails on call. */
        public Builder chatGateway(LlmProvider provider, LlmGateway gateway) {
            chatGateway.put(provider, gateway);
            return this;
        }

        public Builder embedding(EmbeddingGateway gateway) {
            this.embedding = gateway;
            return this;
        }

        public Builder transcription(TranscriptionGateway gateway) {
            this.transcription = gateway;
            return this;
        }

        /** Where configs are kept, such as {@code InMemoryLlmConfigRepository.of(config, ...)}; empty memory by default. */
        public Builder configRepository(LlmConfigRepository repository) {
            this.configRepository = repository;
            return this;
        }

        /** Where prices are kept, in place of memory. */
        public Builder priceRepository(LlmPriceRepository repository) {
            this.priceRepository = repository;
            return this;
        }

        /** How a config's placeholders and keys resolve, in place of the process environment. */
        public Builder secretResolver(SecretResolver resolver) {
            this.secretResolver = resolver;
            return this;
        }

        public LlmRuntime build() {
            if (gatewayProvider.isEmpty() && chatGateway.isEmpty()) {
                ServiceLoader.load(LlmGatewayProvider.class).forEach(this::gatewayProvider);
            }
            return new LlmRuntime(this);
        }
    }
}

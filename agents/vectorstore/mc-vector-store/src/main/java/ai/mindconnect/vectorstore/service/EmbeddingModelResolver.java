package ai.mindconnect.vectorstore.service;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

/** The embedding model a store names through its LLM config, and the vectors it makes. */
public final class EmbeddingModelResolver {

    /** Asked on first need: a store's members and settings are there without an embedding model. */
    private final Supplier<LlmEmbeddingGateway> llmEmbeddingGateway;
    private final Supplier<LlmConfigRepository> llmConfigRepository;
    /** Where a model's {@code ${VAR}} is looked up, as the gateway looks it up. */
    private final Supplier<EnvVarResolver> environment;

    public EmbeddingModelResolver(Supplier<LlmEmbeddingGateway> llmEmbeddingGateway,
                                  Supplier<LlmConfigRepository> llmConfigRepository,
                                  Supplier<EnvVarResolver> environment) {
        this.llmEmbeddingGateway = llmEmbeddingGateway;
        this.llmConfigRepository = llmConfigRepository;
        this.environment = environment;
    }

    /**
     * {@code provider:model}, the key a store's vectors are compared under.
     *
     * @throws IllegalStateException when the store's config does not exist
     */
    public String modelOf(VectorStoreDefinition definition) {
        LlmConfig config = config(definition);
        return config.provider() + ":" + resolved(config.model());
    }

    public List<float[]> embed(VectorStoreDefinition definition, List<String> texts) {
        return llmEmbeddingGateway.get().embed(LlmEmbeddingGatewayRequest.of(config(definition).name(), texts));
    }

    private LlmConfig config(VectorStoreDefinition definition) {
        String configName = definition.embeddingConfig();
        return llmConfigRepository.get().findResolvedByName(configName)
                .orElseThrow(() -> new IllegalStateException("No LlmConfig named '" + configName
                        + "' (store '" + definition.name() + "') — create one pointing at an "
                        + "embedding model, e.g. LM Studio's text-embedding-nomic-embed-text-v1.5"));
    }

    /**
     * The model as the gateway calls it: a config may name it as
     * {@code ${EMBEDDING_MODEL:…}}, and the key must follow the variable — else
     * a store would keep comparing against vectors of the model it named before.
     */
    private String resolved(String model) {
        try {
            return environment.get().shared().resolve(model);
        } catch (IllegalStateException e) {
            return model;
        }
    }
}

package ai.mindconnect.vectorstore.tools;

import java.util.List;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

/** The embedding model a store names through its LLM config, and the vectors it makes. */
final class EmbeddingModels {

    private final LlmEmbeddingGateway llmEmbeddingGateway;
    private final LlmConfigRepository llmConfigRepository;
    /** Where a model's {@code ${VAR}} is looked up, as the gateway looks it up. */
    private final EnvVarResolver environment;

    EmbeddingModels(LlmEmbeddingGateway llmEmbeddingGateway, LlmConfigRepository llmConfigRepository,
                    EnvVarResolver environment) {
        this.llmEmbeddingGateway = llmEmbeddingGateway;
        this.llmConfigRepository = llmConfigRepository;
        this.environment = environment;
    }

    /** {@code provider:model}, the key a store's vectors are compared under. */
    String modelOf(VectorStoreInstance instance) {
        LlmConfig config = config(instance);
        return config.provider() + ":" + resolved(config.model());
    }

    List<float[]> embed(VectorStoreInstance instance, List<String> texts) {
        return llmEmbeddingGateway.embed(config(instance).name(), texts);
    }

    private LlmConfig config(VectorStoreInstance instance) {
        String configName = instance.embeddingConfig();
        return llmConfigRepository.findResolvedByName(configName)
                .orElseThrow(() -> new IllegalStateException("No LlmConfig named '" + configName
                        + "' (store '" + instance.name() + "') — create one pointing at an "
                        + "embedding model, e.g. LM Studio's text-embedding-nomic-embed-text-v1.5"));
    }

    /**
     * The model as the gateway calls it: a config may name it as
     * {@code ${EMBEDDING_MODEL:…}}, and the key must follow the variable — else
     * a store would keep comparing against vectors of the model it named before.
     */
    private String resolved(String model) {
        try {
            return environment.shared().resolve(model);
        } catch (IllegalStateException e) {
            return model;
        }
    }
}

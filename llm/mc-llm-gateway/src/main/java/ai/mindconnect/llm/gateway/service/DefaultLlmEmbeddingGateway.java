package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;

import java.util.List;

/** Embeds through the config behind a name, aliases followed, so that a caller never holds a config. */
public class DefaultLlmEmbeddingGateway implements LlmEmbeddingGateway {

    private final LlmConfigRepository configRepository;
    private final LlmEmbeddingModel embeddingModel;
    private final SecretResolver secretResolver;

    public DefaultLlmEmbeddingGateway(LlmConfigRepository configRepository, LlmEmbeddingModel embeddingModel,
                                      SecretResolver secretResolver) {
        this.configRepository = configRepository;
        this.embeddingModel = embeddingModel;
        this.secretResolver = secretResolver;
    }

    @Override
    public List<float[]> embed(String configName, List<String> texts) {
        LlmConfig config = secretResolver.resolve(configRepository.findResolvedByName(configName)
                .orElseThrow(() -> new UnknownLlmConfigException(configName)));
        return embeddingModel.embed(LlmModelRequestMapper.endpoint(config), config.model(), texts);
    }
}

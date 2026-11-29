package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.model.api.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.gateway.api.port.in.LlmEmbeddingGateway;

import java.util.List;

/** Embeds through the config behind a name, aliases followed, so that a caller never holds a config. */
public class DefaultLlmEmbeddingGateway implements LlmEmbeddingGateway {

    private final LlmConfigRepository configRepository;
    private final LlmEmbeddingModel embeddingModel;
    private final SecretResolver secrets;

    public DefaultLlmEmbeddingGateway(LlmConfigRepository configRepository, LlmEmbeddingModel embeddingModel,
                                      SecretResolver secrets) {
        this.configRepository = configRepository;
        this.embeddingModel = embeddingModel;
        this.secrets = secrets;
    }

    @Override
    public List<float[]> embed(String configName, List<String> texts) {
        LlmConfig config = secrets.resolve(configRepository.findResolvedByName(configName)
                .orElseThrow(() -> new UnknownLlmConfigException(configName)));
        return embeddingModel.embed(LlmModelRequestMapper.endpoint(config), config.model(), texts);
    }
}

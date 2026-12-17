package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.model.domain.LlmEmbeddingModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Embeds through the config behind a name, aliases followed, so that a caller never holds a config. */
public class DefaultLlmEmbeddingGateway implements LlmEmbeddingGateway {

    private static final Logger log = LoggerFactory.getLogger(DefaultLlmEmbeddingGateway.class);

    private final LlmConfigRepository configRepository;
    private final Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels;
    private final SecretResolver secretResolver;

    /** The configs already warned about as typed CHAT, so the log says it once per config. */
    private final Set<String> warnedChatConfigs = ConcurrentHashMap.newKeySet();

    /** @param embeddingModels the embedding model of each provider, by the provider's id */
    public DefaultLlmEmbeddingGateway(LlmConfigRepository configRepository,
                                      Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels,
                                      SecretResolver secretResolver) {
        this.configRepository = configRepository;
        this.embeddingModels = Map.copyOf(embeddingModels);
        this.secretResolver = secretResolver;
    }

    @Override
    public List<float[]> embed(LlmEmbeddingGatewayRequest request) {
        String configName = request.configName();
        LlmConfig config = configRepository.findResolvedByName(configName)
                .orElseThrow(() -> new UnknownLlmConfigException(configName));
        checkType(configName, config);
        config = secretResolver.resolve(config);
        return LlmModelRequestMapper.modelOf(embeddingModels, config, "embedding").embed(
                LlmModelRequestMapper.endpoint(config),
                new LlmEmbeddingModelRequest(config.model(), request.texts()));
    }

    /**
     * A speech-to-text config is refused before the call. A CHAT one is only warned about: a stored config
     * without a type reads as CHAT, and the admin form starts every new config as CHAT, so a working
     * embedding config may carry it.
     */
    private void checkType(String configName, LlmConfig config) {
        if (config.type() == LlmConfigType.SPEECH_TO_TEXT) {
            throw new IllegalStateException("LLM config '" + configName + "' is a "
                    + config.type() + " config, not an embedding one");
        }
        if (config.type() == LlmConfigType.CHAT && warnedChatConfigs.add(config.name())) {
            log.warn("LLM config '{}' embeds although its type is {}; expected {} — set its type", config.name(),
                    config.type(), LlmConfigType.EMBEDDING);
        }
    }
}

package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;

import java.util.Map;

/**
 * Routes speech by config name the way {@link DefaultLlmTranscriptionGateway}
 * routes a transcription: look the name up, follow an alias, resolve the
 * secrets, hand the call to the speech model of the config's provider where one serves only that
 * provider (AssemblyAI), else to the OpenAI-compatible one. A config of the wrong type is
 * refused here, because the provider's answer to a chat model on the speech
 * endpoint says nothing about the actual mistake.
 */
public class DefaultLlmSpeechGateway implements LlmSpeechGateway {

    private final LlmConfigRepository configRepository;
    private final LlmSpeechModel speechModel;
    private final Map<LlmModelProviderId, LlmSpeechModel> speechModelByProvider;
    private final SecretResolver secretResolver;

    /**
     * @param speechModel           for a config of any provider not in the map; {@code null} for none
     * @param speechModelByProvider for a config of a provider it names
     */
    public DefaultLlmSpeechGateway(LlmConfigRepository configRepository, LlmSpeechModel speechModel,
                                   Map<LlmModelProviderId, LlmSpeechModel> speechModelByProvider,
                                   SecretResolver secretResolver) {
        this.configRepository = configRepository;
        this.speechModel = speechModel;
        this.speechModelByProvider = Map.copyOf(speechModelByProvider);
        this.secretResolver = secretResolver;
    }

    @Override
    public LlmSpeechResult synthesize(LlmSpeechGatewayRequest request) {
        String configName = request.configName();
        LlmConfig config = configRepository.findResolvedByName(configName)
                .orElseThrow(() -> new UnknownLlmConfigException(configName));
        if (config.type() != LlmConfigType.TEXT_TO_SPEECH) {
            throw new IllegalStateException("LLM config '" + configName + "' is a "
                    + config.type() + " config, not a text-to-speech one");
        }
        LlmConfig resolved = secretResolver.resolve(config);
        return speechModelOf(resolved).synthesize(LlmModelRequestMapper.endpoint(resolved),
                LlmModelRequestMapper.speechRequest(resolved, request));
    }

    private LlmSpeechModel speechModelOf(LlmConfig config) {
        LlmSpeechModel own = config.provider() == null ? null
                : speechModelByProvider.get(config.provider().providerId());
        if (own != null) return own;
        if (speechModel == null) {
            throw new IllegalStateException("No speech model serves provider " + config.provider()
                    + " of LLM config '" + config.name() + "'");
        }
        return speechModel;
    }
}

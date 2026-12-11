package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;

/**
 * Routes speech by config name the way {@link DefaultLlmTranscriptionGateway}
 * routes a transcription: look the name up, follow an alias, resolve the
 * secrets, hand the call to the speech model. A config of the wrong type is
 * refused here, because the provider's answer to a chat model on the speech
 * endpoint says nothing about the actual mistake.
 */
public class DefaultLlmSpeechGateway implements LlmSpeechGateway {

    private final LlmConfigRepository configRepository;
    private final LlmSpeechModel speechModel;
    private final SecretResolver secretResolver;

    public DefaultLlmSpeechGateway(LlmConfigRepository configRepository, LlmSpeechModel speechModel,
                                   SecretResolver secretResolver) {
        this.configRepository = configRepository;
        this.speechModel = speechModel;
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
        return speechModel.synthesize(LlmModelRequestMapper.endpoint(resolved),
                LlmModelRequestMapper.speechRequest(resolved, request));
    }
}

package ai.mindconnect.llm.gateway.service;


import ai.mindconnect.llm.management.api.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigType;
import ai.mindconnect.llm.gateway.api.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.gateway.api.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.port.out.LlmTranscriptionModel;

import java.util.function.Consumer;

/**
 * Routes a transcription by config name, the way
 * {@link DefaultLlmChatGateway} routes a chat: look the name up, follow an
 * alias to the config behind it, hand the call to the transcription model. Callers name
 * {@code speech-to-text} and an operator decides what that is.
 */
public class DefaultLlmTranscriptionGateway implements LlmTranscriptionGateway {

    private final LlmConfigRepository configRepository;
    private final LlmTranscriptionModel transcriptionModel;
    private final SecretResolver secrets;

    public DefaultLlmTranscriptionGateway(LlmConfigRepository configRepository,
                                          LlmTranscriptionModel transcriptionModel, SecretResolver secrets) {
        this.configRepository = configRepository;
        this.transcriptionModel = transcriptionModel;
        this.secrets = secrets;
    }

    @Override
    public LlmTranscriptionResult transcribe(String configName, LlmTranscriptionGatewayRequest request) {
        LlmConfig config = resolveConfig(configName);
        return transcriptionModel.transcribe(LlmModelRequestMapper.endpoint(config),
                LlmModelRequestMapper.transcriptionRequest(config, request));
    }

    @Override
    public LlmTranscriptionResult transcribe(String configName, LlmTranscriptionGatewayRequest request,
                                          Consumer<String> onDelta) {
        LlmConfig config = resolveConfig(configName);
        return transcriptionModel.transcribe(LlmModelRequestMapper.endpoint(config),
                LlmModelRequestMapper.transcriptionRequest(config, request), onDelta);
    }

    /**
     * The config behind the name, aliases followed and secrets resolved. A config of the wrong type
     * is refused here rather than at the provider: sending a chat model to the
     * transcription endpoint fails with a message about the endpoint, which
     * says nothing about the actual mistake.
     */
    private LlmConfig resolveConfig(String configName) {
        LlmConfig config = configRepository.findResolvedByName(configName)
                .orElseThrow(() -> new UnknownLlmConfigException(configName));
        if (config.type() != LlmConfigType.SPEECH_TO_TEXT) {
            throw new IllegalStateException("LLM config '" + configName + "' is a "
                    + config.type() + " config, not a speech-to-text one");
        }
        return secrets.resolve(config);
    }
}

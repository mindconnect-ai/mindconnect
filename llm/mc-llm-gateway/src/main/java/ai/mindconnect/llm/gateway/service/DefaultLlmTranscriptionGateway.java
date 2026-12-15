package ai.mindconnect.llm.gateway.service;


import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Routes a transcription by config name, the way
 * {@link DefaultLlmChatGateway} routes a chat: look the name up, follow an
 * alias to the config behind it, hand the call to the transcription model of the config's provider
 * where one serves only that provider (AssemblyAI), else to the OpenAI-compatible one. Callers name
 * {@code speech-to-text} and an operator decides what that is.
 */
public class DefaultLlmTranscriptionGateway implements LlmTranscriptionGateway {

    private final LlmConfigRepository configRepository;
    private final LlmTranscriptionModel transcriptionModel;
    private final Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModelByProvider;
    private final SecretResolver secretResolver;

    /**
     * @param transcriptionModel           for a config of any provider not in the map; {@code null} for none
     * @param transcriptionModelByProvider for a config of a provider it names
     */
    public DefaultLlmTranscriptionGateway(LlmConfigRepository configRepository,
                                          LlmTranscriptionModel transcriptionModel,
                                          Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModelByProvider,
                                          SecretResolver secretResolver) {
        this.configRepository = configRepository;
        this.transcriptionModel = transcriptionModel;
        this.transcriptionModelByProvider = Map.copyOf(transcriptionModelByProvider);
        this.secretResolver = secretResolver;
    }

    @Override
    public LlmTranscriptionResult transcribe(LlmTranscriptionGatewayRequest request) {
        LlmConfig config = resolveConfig(request.configName());
        return transcriptionModelOf(config).transcribe(LlmModelRequestMapper.endpoint(config),
                LlmModelRequestMapper.transcriptionRequest(config, request));
    }

    @Override
    public LlmTranscriptionResult transcribe(LlmTranscriptionGatewayRequest request, Consumer<String> onDelta) {
        LlmConfig config = resolveConfig(request.configName());
        return transcriptionModelOf(config).transcribe(LlmModelRequestMapper.endpoint(config),
                LlmModelRequestMapper.transcriptionRequest(config, request), onDelta);
    }

    private LlmTranscriptionModel transcriptionModelOf(LlmConfig config) {
        LlmTranscriptionModel own = config.provider() == null ? null
                : transcriptionModelByProvider.get(config.provider().providerId());
        if (own != null) return own;
        if (transcriptionModel == null) {
            throw new IllegalStateException("No transcription model serves provider " + config.provider()
                    + " of LLM config '" + config.name() + "'");
        }
        return transcriptionModel;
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
        return secretResolver.resolve(config);
    }
}

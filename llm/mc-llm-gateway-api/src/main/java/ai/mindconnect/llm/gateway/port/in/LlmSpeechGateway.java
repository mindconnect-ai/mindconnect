package ai.mindconnect.llm.gateway.port.in;

import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;

/**
 * Turns text into speech — the opposite direction of
 * {@link LlmTranscriptionGateway}. The caller names a config of type
 * {@code TEXT_TO_SPEECH}, or an alias pointing at one, so an operator decides
 * which model and voice answer a {@code text-to-speech} request.
 */
public interface LlmSpeechGateway {

    /**
     * Speaks one piece of text with the config the request names.
     *
     * @throws ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException if no config has that name
     * @throws IllegalStateException                           if the config is not a
     *                                                         text-to-speech config, or
     *                                                         the provider call fails
     */
    LlmSpeechResult synthesize(LlmSpeechGatewayRequest request);
}

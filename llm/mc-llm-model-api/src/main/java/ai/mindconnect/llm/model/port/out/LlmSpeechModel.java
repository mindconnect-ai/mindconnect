package ai.mindconnect.llm.model.port.out;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;

/**
 * The connection to a provider's text-to-speech endpoint — what
 * {@code LlmSpeechGateway} of the gateway API routes to once the config
 * behind a name is known and resolved into an endpoint and a request.
 */
public interface LlmSpeechModel {

    /**
     * Speaks one piece of text.
     *
     * @throws IllegalStateException when the provider call fails or answers
     *                               with an error status
     */
    LlmSpeechResult synthesize(LlmModelEndpoint endpoint, LlmSpeechModelRequest request);
}

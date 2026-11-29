package ai.mindconnect.llm.model.api.port.out;

import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionResult;

import java.util.function.Consumer;

/**
 * The connection to a provider's speech-to-text endpoint — what
 * {@code LlmTranscriptionGateway} of the gateway API routes to once
 * the config behind a name is known and resolved into an endpoint and a request.
 */
public interface LlmTranscriptionModel {

    /**
     * Transcribes one recording.
     *
     * @throws IllegalStateException when the provider call fails or answers
     *                               with an error status
     */
    LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request);

    /**
     * The same call, with the transcript handed over as it forms.
     * {@code onDelta} receives fragments in order; concatenated they are the
     * returned text, which is always the authority.
     *
     * <p>Whether anything actually arrives piecewise is the model's business.
     * A provider or model that answers in one piece calls the consumer once
     * at the end, so a caller's handling is the same either way — the default
     * implementation here does exactly that for a model that cannot stream
     * at all.
     */
    default LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request,
                                              Consumer<String> onDelta) {
        LlmTranscriptionResult result = transcribe(endpoint, request);
        if (onDelta != null && result.text() != null && !result.text().isEmpty()) {
            onDelta.accept(result.text());
        }
        return result;
    }
}

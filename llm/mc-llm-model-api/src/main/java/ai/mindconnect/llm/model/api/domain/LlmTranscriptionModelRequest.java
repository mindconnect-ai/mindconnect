package ai.mindconnect.llm.model.api.domain;

/**
 * What a transcription model sends its provider, resolved by the gateway: the
 * request's language and prompt win over the config's. Language and prompt stay
 * {@code null} when neither says anything, because the endpoints treat an absent
 * language as "detect it", which an empty one would not mean.
 *
 * @param model            the model's name at the provider ({@code whisper-1})
 * @param audio            the encoded audio file's bytes
 * @param filename         file name including the extension the provider sniffs
 * @param contentType      the media type, or {@code null} for a generic one
 * @param language         ISO-639-1 code, or {@code null} to let the model detect it
 * @param prompt           context that steers spelling, or {@code null}
 * @param additionalParams the config's other parameters ({@code response_format}, {@code temperature}, {@code stream})
 */
public record LlmTranscriptionModelRequest(
        String model,
        byte[] audio,
        String filename,
        String contentType,
        String language,
        String prompt,
        LlmParameterMap additionalParams
) {
    public LlmTranscriptionModelRequest {
        if (additionalParams == null) additionalParams = LlmParameterMap.EMPTY;
    }
}

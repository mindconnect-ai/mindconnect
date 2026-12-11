package ai.mindconnect.llm.model.domain;

/**
 * What a speech model sends its provider, resolved by the gateway: the
 * request's voice and format win over the config's. Voice and format stay
 * {@code null} when neither says anything; the model then picks its own default.
 *
 * @param model            the model's name at the provider ({@code gpt-4o-mini-tts})
 * @param text             what to say; never blank
 * @param voice            the provider's voice name, e.g. {@code nova}, or {@code null}
 * @param format           the audio format, e.g. {@code mp3}, {@code opus}, {@code wav}, or {@code null}
 * @param additionalParams the config's other parameters ({@code instructions}, {@code speed})
 */
public record LlmSpeechModelRequest(
        String model,
        String text,
        String voice,
        String format,
        LlmParameterMap additionalParams
) {
    public LlmSpeechModelRequest {
        if (additionalParams == null) additionalParams = LlmParameterMap.EMPTY;
    }
}

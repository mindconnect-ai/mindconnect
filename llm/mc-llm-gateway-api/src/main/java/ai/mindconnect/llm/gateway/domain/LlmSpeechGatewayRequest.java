package ai.mindconnect.llm.gateway.domain;

/**
 * One piece of text to speak. Voice and format are optional: what the request
 * leaves open, the config's additional parameters decide, and after them the
 * model's defaults.
 *
 * @param configName the config's name, or the name of an alias pointing at it
 * @param text       what to say; never blank
 * @param voice      the provider's voice name, e.g. {@code nova}; {@code null} for the config's
 * @param format     the audio format, e.g. {@code mp3}, {@code opus}, {@code wav};
 *                   {@code null} for the config's
 */
public record LlmSpeechGatewayRequest(String configName, String text, String voice, String format) {

    public LlmSpeechGatewayRequest {
        if (configName == null || configName.isBlank()) {
            throw new IllegalArgumentException("configName must not be blank");
        }
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
    }

    /** Text in the config's voice and format — the common case. */
    public static LlmSpeechGatewayRequest of(String configName, String text) {
        return new LlmSpeechGatewayRequest(configName, text, null, null);
    }
}

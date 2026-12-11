package ai.mindconnect.llm.model.domain;

/**
 * Spoken audio as an encoded file, ready to play or store.
 *
 * @param audio       the file's bytes
 * @param contentType its media type, e.g. {@code audio/mpeg}
 */
public record LlmSpeechResult(byte[] audio, String contentType) {
}

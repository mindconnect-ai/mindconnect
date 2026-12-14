package ai.mindconnect.agent.plugin.llm.transcription;

/**
 * A recording to transcribe, and how; only the audio and its file name are required.
 *
 * <pre>{@code
 * transcriptions.submit(TranscriptionSubmission.of(audio, "speech.webm")
 *         .withContentType("audio/webm").withLanguage("en"));
 * }</pre>
 *
 * @param audio       the recording
 * @param filename    what it is stored as
 * @param contentType its media type, or {@code null} when unknown
 * @param configName  the LLM config to transcribe with, or {@code null} for
 *                    {@link TranscriptionService#DEFAULT_CONFIG_NAME} — an alias is followed
 * @param language    the spoken language, or {@code null} to let the model tell
 * @param prompt      words the model should expect, or {@code null}
 */
public record TranscriptionSubmission(byte[] audio, String filename, String contentType, String configName,
                                      String language, String prompt) {

    /** What a recording without a name of its own is stored as. */
    public static final String DEFAULT_FILENAME = "recording.webm";

    /**
     * A submission of {@code audio}, stored as {@code filename} or, without one, as
     * {@link #DEFAULT_FILENAME}, with nothing else said.
     */
    public static TranscriptionSubmission of(byte[] audio, String filename) {
        return new TranscriptionSubmission(audio, filename == null ? DEFAULT_FILENAME : filename, null, null, null,
                null);
    }

    public TranscriptionSubmission withContentType(String contentType) {
        return new TranscriptionSubmission(audio, filename, contentType, configName, language, prompt);
    }

    public TranscriptionSubmission withConfigName(String configName) {
        return new TranscriptionSubmission(audio, filename, contentType, configName, language, prompt);
    }

    public TranscriptionSubmission withLanguage(String language) {
        return new TranscriptionSubmission(audio, filename, contentType, configName, language, prompt);
    }

    public TranscriptionSubmission withPrompt(String prompt) {
        return new TranscriptionSubmission(audio, filename, contentType, configName, language, prompt);
    }

    /** The config the job uses: the one named, else the default. */
    public String configNameOrDefault() {
        return configName == null ? TranscriptionService.DEFAULT_CONFIG_NAME : configName;
    }
}

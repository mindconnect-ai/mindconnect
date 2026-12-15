package ai.mindconnect.llm.gateway.configtest;

import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * Tests an LLM config through the gateways, so an admin can verify that key and model are wired correctly without
 * an agent session: a one-shot chat message, an embedding, a transcription or a spoken text for a config of that
 * type. The calls take the path production traffic takes, aliases included. A provider failure, or a gateway the
 * installation lacks, comes back as an error result, so the caller can render it.
 *
 * <p>Who may test which config is decided by the access plugin, where one is installed: {@code USE} on the config.
 */
public interface LlmConfigTestService {

    /**
     * The test a config of its type takes with a text: a chat turn, an embedding, or the text spoken.
     *
     * @throws IllegalArgumentException for an empty message
     */
    Result test(LlmConfig config, String message);

    /**
     * Speech-to-text configs: the uploaded recording is transcribed.
     *
     * @param filename    the upload's name; its extension tells the provider which container the bytes are in
     * @param contentType the upload's media type, or {@code null}
     */
    Result testTranscription(LlmConfig config, byte[] audio, String filename, String contentType);

    /** Text-to-speech configs: the text is spoken and the audio comes back with the result. */
    SpeechTest testSpeech(LlmConfig config, String text);

    /** A speech test's outcome plus, when it worked, the spoken audio. */
    record SpeechTest(Result result, byte[] audio, String contentType) {
        static SpeechTest failed(Result result) {
            return new SpeechTest(result, null, null);
        }
    }

    /** A successful response or a failed one; consumers branch on {@link #ok}. */
    record Result(
            boolean ok,
            String text,
            String errorMessage,
            int inputTokens,
            int outputTokens,
            long durationMs,
            String finishReason
    ) {
        public static Result ok(String text, int in, int out, long ms, String finish) {
            return new Result(true, text, null, in, out, ms, finish);
        }

        public static Result error(String errorMessage, long ms) {
            return new Result(false, null, errorMessage, 0, 0, ms, "");
        }
    }
}

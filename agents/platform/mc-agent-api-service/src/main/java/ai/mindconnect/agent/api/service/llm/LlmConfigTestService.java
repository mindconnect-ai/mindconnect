package ai.mindconnect.agent.api.service.llm;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;

/**
 * Tests an LLM config, for the REST API ({@link LlmConfigApiService#test}) and the admin UI: a one-shot message to the
 * config, so an admin can verify that key and model are wired correctly without an agent session; an embedding,
 * a transcription or a spoken text for a config of that type. It routes through {@link DefaultLlmChatGateway} so the
 * test exercises the same path as production traffic, alias resolution included. The gateways for embeddings,
 * speech-to-text and text-to-speech are optional in a host application: a test of such a config without one comes
 * back as an error result.
 *
 * <p>Each test needs {@link AccessAction#USE} on the config, asked of the installation's {@link AccessGuard} for
 * whoever the request runs for; where no guard is installed nothing is asked.
 */
public class LlmConfigTestService {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigTestService.class);

    private final DefaultLlmChatGateway chatGateway;
    private final ManagementRuntime runtime;

    public LlmConfigTestService(DefaultLlmChatGateway chatGateway, ManagementRuntime runtime) {
        this.chatGateway = chatGateway;
        this.runtime = runtime;
    }

    /**
     * The test a config of its type takes with a text: a chat turn, an embedding, or the text spoken. A provider
     * failure comes back as an error result, so the caller can render it.
     *
     * @throws IllegalArgumentException for an empty message
     */
    public Result test(LlmConfig config, String message) {
        requireUse(config);
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must not be empty");
        }
        if (config.isEmbedding()) return embed(config, message);
        if (config.isSpeechToText()) {
            // Nothing to send as text — this type is tested with a recording.
            return Result.error("A speech-to-text config is tested by uploading a recording", 0);
        }
        if (config.type() == LlmConfigType.TEXT_TO_SPEECH) return speak(config, message).result();
        return chat(config, message);
    }

    /**
     * Speech-to-text configs: the uploaded recording is transcribed.
     *
     * @param filename    the upload's name; its extension tells the provider
     *                    which container the bytes are in
     * @param contentType the upload's media type, or {@code null}
     */
    public Result testTranscription(LlmConfig config, byte[] audio, String filename, String contentType) {
        requireUse(config);
        Optional<LlmTranscriptionGateway> transcription = transcriptionGateway();
        if (transcription.isEmpty()) {
            return Result.error("No transcription gateway configured in this application", 0);
        }
        if (audio == null || audio.length == 0) {
            return Result.error("The upload was empty", 0);
        }
        return timed("Transcription", config, elapsed -> {
            LlmTranscriptionResult result = transcription.get().transcribe(
                    LlmTranscriptionGatewayRequest.of(config.name(), audio, filename, contentType));
            log.info("Transcription test '{}' OK in {} ms ({} characters)",
                    config.name(), elapsed.getAsLong(), result.text().length());
            String text = result.text().isBlank() ? "(silence — the model heard nothing)" : result.text();
            return Result.ok(text, result.inputTokens(), result.outputTokens(), elapsed.getAsLong(),
                    describeAudio(filename, result));
        }, failed -> failed);
    }

    /**
     * Text-to-speech configs: the text is spoken and the audio comes back with
     * the result, so the admin hears the voice rather than reads about it.
     */
    public SpeechTest testSpeech(LlmConfig config, String text) {
        requireUse(config);
        return speak(config, text);
    }

    /** One chat turn, streamed as production traffic is. */
    private Result chat(LlmConfig config, String message) {
        return timed("LLM", config, elapsed -> {
            StringBuilder text = new StringBuilder();
            var done = new LlmChatStreamChunk.Done[1];
            chatGateway.chatStreaming(LlmChatGatewayRequest.of(config.name(), List.of(LlmMessage.user(message))),
                    chunk -> {
                        if (chunk instanceof LlmChatStreamChunk.TextDelta delta) {
                            text.append(delta.text());
                        } else if (chunk instanceof LlmChatStreamChunk.Done end) {
                            done[0] = end;
                        }
                    });
            int inTokens = done[0] != null ? done[0].inputTokens() : 0;
            int outTokens = done[0] != null ? done[0].outputTokens() : 0;
            String finish = done[0] != null && done[0].finishReason() != null ? done[0].finishReason().name() : "";
            log.info("LLM test '{}' OK in {} ms ({} in / {} out tokens)",
                    config.name(), elapsed.getAsLong(), inTokens, outTokens);
            return Result.ok(text.toString(), inTokens, outTokens, elapsed.getAsLong(), finish);
        }, failed -> failed);
    }

    /**
     * The text embedded: the result shows the vector's dimension plus its first values — enough to see that
     * endpoint, model and key line up.
     */
    private Result embed(LlmConfig config, String message) {
        Optional<LlmEmbeddingGateway> embeddingGateway = embeddingGateway();
        if (embeddingGateway.isEmpty()) {
            return Result.error("No embeddings gateway configured in this application", 0);
        }
        return timed("Embedding", config, elapsed -> {
            float[] vector = embeddingGateway.get()
                    .embed(LlmEmbeddingGatewayRequest.of(config.name(), List.of(message))).get(0);
            StringBuilder preview = new StringBuilder();
            for (int i = 0; i < Math.min(8, vector.length); i++) {
                if (i > 0) preview.append(", ");
                preview.append(String.format(Locale.ROOT, "%.4f", vector[i]));
            }
            log.info("Embedding test '{}' OK in {} ms (dimension {})", config.name(), elapsed.getAsLong(),
                    vector.length);
            return Result.ok("Vector dimension " + vector.length + " — ["
                    + preview + (vector.length > 8 ? ", …" : "") + "]", 0, 0, elapsed.getAsLong(), "embedding");
        }, failed -> failed);
    }

    private SpeechTest speak(LlmConfig config, String text) {
        Optional<LlmSpeechGateway> speech = speechGateway();
        if (speech.isEmpty()) {
            return SpeechTest.failed(Result.error("No speech gateway configured in this application", 0));
        }
        if (text == null || text.isBlank()) {
            return SpeechTest.failed(Result.error("Enter a text to speak", 0));
        }
        return timed("Speech", config, elapsed -> {
            LlmSpeechResult audio = speech.get().synthesize(LlmSpeechGatewayRequest.of(config.name(), text));
            log.info("Speech test '{}' OK in {} ms ({} bytes)", config.name(), elapsed.getAsLong(),
                    audio.audio().length);
            String meta = audio.contentType() + " · " + Math.max(1, audio.audio().length / 1024) + " KB";
            return new SpeechTest(Result.ok(text, 0, 0, elapsed.getAsLong(), meta), audio.audio(),
                    audio.contentType());
        }, SpeechTest::failed);
    }

    /** One provider call of a test, told how long it has taken so far. */
    @FunctionalInterface
    private interface Attempt<T> {
        T run(LongSupplier elapsedMs) throws Exception;
    }

    /**
     * Runs the attempt; a failure becomes the error result {@code failed} wraps, with the unwrapped root cause, and
     * is logged with its full stack, so the underlying I/O error is diagnosable.
     */
    private static <T> T timed(String kind, LlmConfig config, Attempt<T> attempt, Function<Result, T> failed) {
        long start = System.currentTimeMillis();
        try {
            return attempt.run(() -> System.currentTimeMillis() - start);
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - start;
            String detail = describeCause(e);
            log.warn("{} test '{}' failed after {} ms: {}", kind, config.name(), durMs, detail, e);
            return failed.apply(Result.error(detail, durMs));
        }
    }

    /** A speech test's outcome plus, when it worked, the spoken audio. */
    public record SpeechTest(Result result, byte[] audio, String contentType) {
        static SpeechTest failed(Result result) {
            return new SpeechTest(result, null, null);
        }
    }

    /** The meta line of a transcription test: file, detected language, length. */
    private static String describeAudio(String filename, LlmTranscriptionResult result) {
        StringBuilder sb = new StringBuilder(filename);
        if (result.language() != null) sb.append(" · ").append(result.language());
        if (result.durationSeconds() != null) {
            sb.append(String.format(Locale.ROOT, " · %.1f s", result.durationSeconds()));
        }
        return sb.toString();
    }

    /**
     * Renders the exception plus its deepest cause. Provider adapters wrap the
     * real failure (e.g. {@code java.net.ConnectException: Connection refused},
     * an HTTP 401/404 body) in a generic {@link RuntimeException}; without
     * unwrapping, the dialog would only show the opaque wrapper message.
     */
    private static String describeCause(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String head = e.getClass().getSimpleName()
                + (e.getMessage() != null ? ": " + e.getMessage() : "");
        if (root == e) return head;
        return head + " (cause: " + root.getClass().getSimpleName()
                + (root.getMessage() != null ? ": " + root.getMessage() : "") + ")";
    }

    /** A successful response or a failed one; consumers branch on {@link #ok}. */
    public record Result(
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

    /** @throws AccessDeniedException if whoever the request runs for may not use the config */
    private void requireUse(LlmConfig config) {
        runtime.current().accessGuard().require(AccessAction.USE, AccessResource.LlmConfig.of(config.name()));
    }

    private Optional<LlmTranscriptionGateway> transcriptionGateway() {
        return runtime.find(LlmTranscriptionGateway.class);
    }

    private Optional<LlmEmbeddingGateway> embeddingGateway() {
        return runtime.find(LlmEmbeddingGateway.class);
    }

    private Optional<LlmSpeechGateway> speechGateway() {
        return runtime.find(LlmSpeechGateway.class);
    }
}

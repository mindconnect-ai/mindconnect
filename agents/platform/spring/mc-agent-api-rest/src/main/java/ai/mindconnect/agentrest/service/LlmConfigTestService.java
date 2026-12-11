package ai.mindconnect.agentrest.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.gateway.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.domain.LlmEmbeddingGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.gateway.service.DefaultLlmChatGateway;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Sends a one-shot message to a configured LLM, so an admin can verify that
 * key and model are wired correctly without an agent session.
 *
 * <p>Routes through {@link DefaultLlmChatGateway} so the test exercises the
 * same path as production traffic, alias resolution included. Each test needs
 * {@link AccessAction#USE} on the config, asked of the installation's
 * {@link AccessGuard} for whoever the request runs for — the REST API's and the
 * admin UI's test alike; where no guard is installed nothing is asked.
 */
@Service
public class LlmConfigTestService {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigTestService.class);

    private final DefaultLlmChatGateway chatGateway;
    private final ObjectProvider<LlmEmbeddingGateway> embeddingsProvider;
    private final ObjectProvider<LlmTranscriptionGateway> transcriptionProvider;
    private final ObjectProvider<LlmSpeechGateway> speechProvider;
    private final ObjectProvider<PluginRegistry> registry;

    public LlmConfigTestService(DefaultLlmChatGateway chatGateway,
                                ObjectProvider<LlmEmbeddingGateway> embeddingsProvider,
                                ObjectProvider<LlmTranscriptionGateway> transcriptionProvider,
                                ObjectProvider<LlmSpeechGateway> speechProvider,
                                ObjectProvider<PluginRegistry> registry) {
        this.chatGateway = chatGateway;
        this.embeddingsProvider = embeddingsProvider;
        this.transcriptionProvider = transcriptionProvider;
        this.speechProvider = speechProvider;
        this.registry = registry;
    }

    /** A provider failure comes back as an error result, so the caller can render it. */
    public Result test(LlmConfig config, String message) {
        requireUse(config);
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must not be empty");
        }
        if (config.isEmbedding()) {
            return testEmbedding(config, message);
        }
        if (config.isSpeechToText()) {
            // Nothing to send as text — this type is tested with a recording.
            return Result.error("A speech-to-text config is tested by uploading a recording", 0);
        }
        if (config.type() == LlmConfigType.TEXT_TO_SPEECH) {
            return testSpeech(config, message).result();
        }
        long t0 = System.currentTimeMillis();
        LlmChatGatewayRequest req = LlmChatGatewayRequest.of(config.name(), List.of(LlmMessage.user(message)));
        StringBuilder text = new StringBuilder();
        var done = new LlmChatStreamChunk.Done[1];
        try {
            chatGateway.chatStreaming(req, chunk -> {
                if (chunk instanceof LlmChatStreamChunk.TextDelta td) {
                    text.append(td.text());
                } else if (chunk instanceof LlmChatStreamChunk.Done d) {
                    done[0] = d;
                }
            });
            long durMs = System.currentTimeMillis() - t0;
            int inTokens = done[0] != null ? done[0].inputTokens() : 0;
            int outTokens = done[0] != null ? done[0].outputTokens() : 0;
            String finish = done[0] != null && done[0].finishReason() != null
                    ? done[0].finishReason().name() : "";
            log.info("LLM test '{}' OK in {} ms ({} in / {} out tokens)",
                    config.name(), durMs, inTokens, outTokens);
            return Result.ok(text.toString(), inTokens, outTokens, durMs, finish);
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - t0;
            String detail = describeCause(e);
            // Full stack at WARN so the underlying I/O error is diagnosable; the
            // dialog/Result gets the unwrapped root cause instead of the generic
            // "Failed to stream from OpenAI-compatible endpoint" wrapper.
            log.warn("LLM test '{}' failed after {} ms: {}", config.name(), durMs, detail, e);
            return Result.error(detail, durMs);
        }
    }

    /**
     * Embedding configs: instead of a chat turn, the text is embedded and the
     * result shows the vector's dimension plus its first values — enough to
     * see that endpoint, model and key line up.
     */
    private Result testEmbedding(LlmConfig config, String message) {
        long t0 = System.currentTimeMillis();
        LlmEmbeddingGateway llmEmbeddingGateway = embeddingsProvider.getIfAvailable();
        if (llmEmbeddingGateway == null) {
            return Result.error("No embeddings gateway configured in this application", 0);
        }
        try {
            float[] vector = llmEmbeddingGateway.embed(LlmEmbeddingGatewayRequest.of(config.name(), List.of(message))).get(0);
            long durMs = System.currentTimeMillis() - t0;
            StringBuilder preview = new StringBuilder();
            for (int i = 0; i < Math.min(8, vector.length); i++) {
                if (i > 0) preview.append(", ");
                preview.append(String.format(java.util.Locale.ROOT, "%.4f", vector[i]));
            }
            log.info("Embedding test '{}' OK in {} ms (dimension {})",
                    config.name(), durMs, vector.length);
            return Result.ok("Vector dimension " + vector.length + " — ["
                    + preview + (vector.length > 8 ? ", …" : "") + "]",
                    0, 0, durMs, "embedding");
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - t0;
            String detail = describeCause(e);
            log.warn("Embedding test '{}' failed after {} ms: {}", config.name(), durMs, detail, e);
            return Result.error(detail, durMs);
        }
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
        long t0 = System.currentTimeMillis();
        LlmTranscriptionGateway transcription = transcriptionProvider.getIfAvailable();
        if (transcription == null) {
            return Result.error("No transcription gateway configured in this application", 0);
        }
        if (audio == null || audio.length == 0) {
            return Result.error("The upload was empty", 0);
        }
        try {
            // By name, like the chat test — so the test follows an alias exactly
            // as production traffic does.
            LlmTranscriptionResult result = transcription.transcribe(
                    LlmTranscriptionGatewayRequest.of(config.name(), audio, filename, contentType));
            long durMs = System.currentTimeMillis() - t0;
            log.info("Transcription test '{}' OK in {} ms ({} characters)",
                    config.name(), durMs, result.text().length());
            String text = result.text().isBlank() ? "(silence — the model heard nothing)" : result.text();
            return Result.ok(text, result.inputTokens(), result.outputTokens(), durMs,
                    describeAudio(filename, result));
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - t0;
            String detail = describeCause(e);
            log.warn("Transcription test '{}' failed after {} ms: {}", config.name(), durMs, detail, e);
            return Result.error(detail, durMs);
        }
    }

    /**
     * Text-to-speech configs: the text is spoken and the audio comes back with
     * the result, so the admin hears the voice rather than reads about it.
     * By name, like the other tests, so an alias is followed.
     */
    public SpeechTest testSpeech(LlmConfig config, String text) {
        requireUse(config);
        long t0 = System.currentTimeMillis();
        LlmSpeechGateway speech = speechProvider.getIfAvailable();
        if (speech == null) {
            return SpeechTest.failed(Result.error("No speech gateway configured in this application", 0));
        }
        if (text == null || text.isBlank()) {
            return SpeechTest.failed(Result.error("Enter a text to speak", 0));
        }
        try {
            LlmSpeechResult audio = speech.synthesize(LlmSpeechGatewayRequest.of(config.name(), text));
            long durMs = System.currentTimeMillis() - t0;
            log.info("Speech test '{}' OK in {} ms ({} bytes)", config.name(), durMs, audio.audio().length);
            String meta = audio.contentType() + " · " + Math.max(1, audio.audio().length / 1024) + " KB";
            return new SpeechTest(Result.ok(text, 0, 0, durMs, meta), audio.audio(), audio.contentType());
        } catch (Exception e) {
            long durMs = System.currentTimeMillis() - t0;
            String detail = describeCause(e);
            log.warn("Speech test '{}' failed after {} ms: {}", config.name(), durMs, detail, e);
            return SpeechTest.failed(Result.error(detail, durMs));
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
            sb.append(String.format(java.util.Locale.ROOT, " · %.1f s", result.durationSeconds()));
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
        Optional.ofNullable(registry.getIfAvailable()).flatMap(found -> found.find(AccessGuard.class))
                .ifPresent(guard -> guard.require(AccessAction.USE, AccessResource.LlmConfig.of(config.name())));
    }
}

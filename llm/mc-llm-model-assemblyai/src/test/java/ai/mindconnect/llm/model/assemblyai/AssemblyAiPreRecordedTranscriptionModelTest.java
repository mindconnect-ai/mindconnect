package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The AssemblyAI adapter against a fake of its API: what it uploads and asks for, how it waits for
 * the transcript, and how each way of failing arrives.
 */
class AssemblyAiPreRecordedTranscriptionModelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] AUDIO = "not really audio".getBytes(StandardCharsets.UTF_8);
    private static final TranscriptPolling QUICK =
            new TranscriptPolling(Duration.ofMillis(5), Duration.ofMillis(20), Duration.ofSeconds(5));
    private static final String COMPLETED = """
            {"id":"t-1","status":"completed","text":"Ganz gut, ich war im Park.","confidence":0.87,
             "language_code":"de","audio_duration":3}
            """;

    private HttpServer server;
    private final AtomicReference<byte[]> uploaded = new AtomicReference<>();
    private final AtomicReference<String> transcriptRequest = new AtomicReference<>();
    private final CopyOnWriteArrayList<String> authorizations = new CopyOnWriteArrayList<>();
    /** What the transcript reads answer, one after another; the last one stays. */
    private final Queue<String> statuses = new ArrayDeque<>();
    private volatile int uploadStatus = 200;
    private volatile int readCount;

    @BeforeEach
    void startServer() throws IOException {
        // Not on all interfaces: a process listening on 127.0.0.1 with the same port would get the calls.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/upload", exchange -> {
            authorizations.add(exchange.getRequestHeaders().getFirst("authorization"));
            uploaded.set(exchange.getRequestBody().readAllBytes());
            if (uploadStatus != 200) {
                answer(exchange, uploadStatus, "{\"error\": \"Authentication error, API token missing/invalid\"}");
                return;
            }
            answer(exchange, 200, "{\"upload_url\":\"https://cdn.assemblyai.com/upload/u-1\"}");
        });
        server.createContext("/v2/transcript", exchange -> {
            authorizations.add(exchange.getRequestHeaders().getFirst("authorization"));
            if ("POST".equals(exchange.getRequestMethod())) {
                transcriptRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                answer(exchange, 200, "{\"id\":\"t-1\",\"status\":\"queued\"}");
                return;
            }
            readCount++;
            String status;
            synchronized (statuses) {
                status = statuses.size() > 1 ? statuses.poll() : statuses.peek();
            }
            answer(exchange, 200, status);
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void answerReads(String... answers) {
        synchronized (statuses) {
            statuses.addAll(Arrays.asList(answers));
        }
    }

    private LlmModelEndpoint endpoint() {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
    }

    private static AssemblyAiPreRecordedTranscriptionModel transcriptionModel(TranscriptPolling polling) {
        return new AssemblyAiPreRecordedTranscriptionModel(new OkHttpClient(), MAPPER, polling);
    }

    private static LlmTranscriptionModelRequest recording(String model, String language) {
        return new LlmTranscriptionModelRequest(model, AUDIO, "speech.webm", "audio/webm", language, null,
                new LlmParameterMap(Map.of()));
    }

    @Test
    void theTranscriptComesBackWithTextLanguageDurationAndConfidence() throws IOException {
        answerReads(COMPLETED);

        LlmTranscriptionResult result = transcriptionModel(QUICK).transcribe(endpoint(), recording("universal-2", "de"));

        assertThat(result.text()).isEqualTo("Ganz gut, ich war im Park.");
        assertThat(result.language()).isEqualTo("de");
        assertThat(result.durationSeconds()).isEqualTo(3.0);
        assertThat(result.confidence()).isEqualTo(0.87);
        assertThat(uploaded.get()).as("the recording's bytes, as they are").isEqualTo(AUDIO);
        JsonNode asked = MAPPER.readTree(transcriptRequest.get());
        assertThat(asked.path("audio_url").asText()).isEqualTo("https://cdn.assemblyai.com/upload/u-1");
        assertThat(asked.path("speech_models").get(0).asText()).isEqualTo("universal-2");
        assertThat(authorizations).as("the key without a scheme, on every call").containsOnly("test-key");
    }

    @Test
    void theSpokenLanguageIsPassedAndWithoutOneAssemblyAiDetectsIt() throws IOException {
        answerReads(COMPLETED);
        AssemblyAiPreRecordedTranscriptionModel model = transcriptionModel(QUICK);

        model.transcribe(endpoint(), recording("assemblyai-stt-3-7", "en-US"));
        JsonNode named = MAPPER.readTree(transcriptRequest.get());
        model.transcribe(endpoint(), recording(null, null));
        JsonNode detected = MAPPER.readTree(transcriptRequest.get());

        assertThat(named.path("language_code").asText()).isEqualTo("en_us");
        assertThat(named.has("language_detection")).isFalse();
        assertThat(detected.path("language_detection").asBoolean()).isTrue();
        assertThat(detected.has("language_code")).isFalse();
        assertThat(detected.has("speech_models")).as("no model: AssemblyAI chooses").isFalse();
    }

    @Test
    void itAsksAgainUntilTheTranscriptIsCompleted() {
        answerReads("{\"id\":\"t-1\",\"status\":\"queued\"}", "{\"id\":\"t-1\",\"status\":\"processing\"}",
                "{\"id\":\"t-1\",\"status\":\"processing\"}", COMPLETED);

        LlmTranscriptionResult result = transcriptionModel(QUICK).transcribe(endpoint(), recording("universal-2", "de"));

        assertThat(result.text()).isEqualTo("Ganz gut, ich war im Park.");
        assertThat(readCount).isEqualTo(4);
    }

    @Test
    void aTranscriptThatEndsInErrorFailsWithAssemblyAisReason() {
        answerReads("{\"id\":\"t-1\",\"status\":\"processing\"}",
                "{\"id\":\"t-1\",\"status\":\"error\",\"error\":\"File does not appear to contain audio.\"}");

        assertThatThrownBy(() -> transcriptionModel(QUICK).transcribe(endpoint(), recording("universal-2", "de")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AssemblyAI transcription failed")
                .hasMessageContaining("File does not appear to contain audio.");
    }

    @Test
    void aRefusedKeyFailsWithTheStatusAndTheReasonButNotTheKey() {
        uploadStatus = 401;

        assertThatThrownBy(() -> transcriptionModel(QUICK).transcribe(endpoint(), recording("universal-2", "de")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("(401)")
                .hasMessageContaining("Authentication error, API token missing/invalid")
                .hasMessageNotContaining("test-key");
        assertThat(transcriptRequest.get()).as("no transcript is asked for").isNull();
    }

    @Test
    void aTranscriptNotDoneInTimeFails() {
        answerReads("{\"id\":\"t-1\",\"status\":\"processing\"}");
        TranscriptPolling impatient = new TranscriptPolling(Duration.ofMillis(5), Duration.ofMillis(10),
                Duration.ofMillis(100));

        assertThatThrownBy(() -> transcriptionModel(impatient).transcribe(endpoint(), recording("universal-2", "de")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("t-1")
                .hasMessageContaining("not done");
        assertThat(readCount).as("it kept asking until the time was up").isGreaterThan(1);
    }

    @Test
    void theWaitDoublesUpToTheLongest() {
        TranscriptPolling polling = new TranscriptPolling(Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMinutes(1));

        assertThat(polling.after(Duration.ofMillis(250))).isEqualTo(Duration.ofMillis(500));
        assertThat(polling.after(Duration.ofSeconds(2))).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void aConfidenceOutsideOfZeroToOneIsClampedAndAMissingOneStaysUnknown() throws IOException {
        assertThat(AssemblyAiAnswer.confidence(MAPPER.readTree("{\"confidence\":1.2}"))).isEqualTo(1.0);
        assertThat(AssemblyAiAnswer.confidence(MAPPER.readTree("{\"confidence\":null}"))).isNull();
    }
}

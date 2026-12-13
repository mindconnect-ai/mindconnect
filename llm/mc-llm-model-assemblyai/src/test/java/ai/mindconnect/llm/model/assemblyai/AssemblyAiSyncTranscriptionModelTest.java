package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The AssemblyAI Sync STT adapter against a fake of its API, and the bundle that picks it or the
 * pre-recorded one by the config's model.
 */
class AssemblyAiSyncTranscriptionModelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] AUDIO = "not really audio".getBytes(StandardCharsets.UTF_8);
    private static final String TRANSCRIBED = """
            {"text":"Ganz gut, ich war im Park.","words":[{"text":"Ganz","confidence":0.9}],
             "confidence":0.87,"audio_duration_ms":2500,"session_id":"s-1","request_time_ms":243.7}
            """;

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> requestContentType = new AtomicReference<>();
    private final AtomicReference<String> model = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger syncCalls = new AtomicInteger();
    private volatile int status = 200;
    private volatile String answer = TRANSCRIBED;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/transcribe", exchange -> {
            syncCalls.incrementAndGet();
            requestContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            model.set(exchange.getRequestHeaders().getFirst("X-AAI-Model"));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            answer(exchange, status, answer);
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type",
                status == 200 ? "application/json" : "application/problem+json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private LlmModelEndpoint endpoint() {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/", "test-key");
    }

    private static AssemblyAiSyncTranscriptionModel transcriptionModel() {
        return new AssemblyAiSyncTranscriptionModel(new OkHttpClient(), MAPPER);
    }

    private static LlmTranscriptionModelRequest utterance(String model, String language) {
        return new LlmTranscriptionModelRequest(model, AUDIO, "speech.webm", "audio/webm;codecs=opus", language,
                null, new LlmParameterMap(Map.of()));
    }

    @Test
    void oneCallBringsTheTranscriptWithDurationAndConfidence() {
        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), utterance("universal-3-6-pro", "de"));

        assertThat(result.text()).isEqualTo("Ganz gut, ich war im Park.");
        assertThat(result.durationSeconds()).isEqualTo(2.5);
        assertThat(result.confidence()).isEqualTo(0.87);
        assertThat(result.language()).as("the sync API reports no language").isNull();
        assertThat(syncCalls.get()).isEqualTo(1);
        assertThat(model.get()).isEqualTo("universal-3-6-pro");
        assertThat(authorization.get()).as("the key without a scheme").isEqualTo("test-key");
        assertThat(requestContentType.get()).startsWith("multipart/form-data");
        assertThat(requestBody.get())
                .contains("name=\"audio\"; filename=\"speech.webm\"")
                .contains("Content-Type: audio/webm\r\n")
                .contains("not really audio");
    }

    @Test
    void theSpokenLanguageIsPassedAndWithoutOneNoConfigIsSent() throws IOException {
        AssemblyAiSyncTranscriptionModel transcriptionModel = transcriptionModel();

        transcriptionModel.transcribe(endpoint(), utterance("universal-3-6-pro", "de"));
        String named = requestBody.get();
        transcriptionModel.transcribe(endpoint(), utterance("universal-3-6-pro", null));
        String detected = requestBody.get();

        assertThat(named).contains("name=\"config\"").contains("{\"language_codes\":[\"de\"]}");
        assertThat(MAPPER.readTree(transcriptionModel.config("en-UK")).path("language_codes").get(0).asText())
                .isEqualTo("en_uk");
        assertThat(detected).doesNotContain("name=\"config\"").doesNotContain("language_codes");
    }

    @Test
    void aConfidenceAboveOneIsClamped() {
        answer = "{\"text\":\"Ja.\",\"words\":[],\"confidence\":1.3,\"audio_duration_ms\":400,\"session_id\":\"s-2\"}";

        assertThat(transcriptionModel().transcribe(endpoint(), utterance("universal-3-6-pro", "de")).confidence())
                .isEqualTo(1.0);
    }

    @Test
    void aRefusedCallFailsWithTheStatusAndTheReasonButNotTheKey() {
        status = 400;
        answer = "{\"status\":400,\"title\":\"Audio Too Short\",\"detail\":\"Audio must be at least 80 ms long.\"}";

        assertThatThrownBy(() -> transcriptionModel().transcribe(endpoint(), utterance("universal-3-6-pro", "de")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("(400)")
                .hasMessageContaining("Audio must be at least 80 ms long.")
                .hasMessageNotContaining("test-key");
    }

    @Test
    void theBundlePicksTheInterfaceByTheConfigsModel() {
        try (AssemblyAiModelBundle bundle = new AssemblyAiModelBundle(new OkHttpClient(), MAPPER)) {
            assertThat(bundle.transcriptionModelFor("universal-3-6-pro")).isInstanceOf(AssemblyAiSyncTranscriptionModel.class);
            assertThat(bundle.transcriptionModelFor(" universal-3-6-pro ")).isInstanceOf(AssemblyAiSyncTranscriptionModel.class);
            assertThat(bundle.transcriptionModelFor("assemblyai-stt-3-7")).isInstanceOf(AssemblyAiPreRecordedTranscriptionModel.class);
            assertThat(bundle.transcriptionModelFor("universal-2")).isInstanceOf(AssemblyAiPreRecordedTranscriptionModel.class);
            assertThat(bundle.transcriptionModelFor(null)).isInstanceOf(AssemblyAiPreRecordedTranscriptionModel.class);

            LlmTranscriptionResult result = bundle.transcriptionModelByProvider().get(AssemblyAiModelBundle.PROVIDER)
                    .transcribe(endpoint(), utterance("universal-3-6-pro", "de"));

            assertThat(result.text()).isEqualTo("Ganz gut, ich war im Park.");
            assertThat(syncCalls.get()).as("the sync model goes through the one call").isEqualTo(1);
        }
    }
}

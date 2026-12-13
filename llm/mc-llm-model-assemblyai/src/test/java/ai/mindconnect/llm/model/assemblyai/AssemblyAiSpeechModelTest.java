package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The AssemblyAI speech adapter against a fake of its API, and the bundle that hands it out. */
class AssemblyAiSpeechModelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] MP3 = {(byte) 0xFF, (byte) 0xFB, 0x10, 0x20};

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String contentType = "audio/mpeg";
    private volatile byte[] answer = MP3;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/speech", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, answer.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(answer);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private LlmModelEndpoint endpoint() {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/", "test-key");
    }

    private static AssemblyAiSpeechModel speechModel() {
        return new AssemblyAiSpeechModel(new OkHttpClient(), MAPPER);
    }

    private static LlmSpeechModelRequest sentence(String voice, String format, Map<String, Object> params) {
        return new LlmSpeechModelRequest("assemblyai-tts-1-1", "Guten Tag.", voice, format, new LlmParameterMap(params));
    }

    @Test
    void oneCallBringsTheWholeClipAsMp3() throws IOException {
        LlmSpeechResult result = speechModel().synthesize(endpoint(), sentence(null, null, Map.of()));

        assertThat(result.audio()).containsExactly(MP3);
        assertThat(result.contentType()).isEqualTo("audio/mpeg");
        assertThat(authorization.get()).as("the key without a scheme").isEqualTo("test-key");
        JsonNode body = MAPPER.readTree(requestBody.get());
        assertThat(body.path("text").asText()).isEqualTo("Guten Tag.");
        assertThat(body.path("model_id").asText()).isEqualTo("assemblyai-tts-1-1");
        assertThat(body.path("encoding").asText()).isEqualTo("mp3");
        assertThat(body.path("stream").asBoolean(true)).as("the whole clip, not a stream").isFalse();
        assertThat(body.has("voice_id")).as("the language's default voice").isFalse();
        assertThat(body.has("language")).isFalse();
        assertThat(body.has("container")).isFalse();
    }

    @Test
    void theVoiceTheLanguageAndTheFormatArePassed() throws IOException {
        contentType = "audio/wav";

        LlmSpeechResult result = speechModel().synthesize(endpoint(),
                sentence("aai-magdalena", "wav", Map.of("language", "german")));

        JsonNode body = MAPPER.readTree(requestBody.get());
        assertThat(body.path("voice_id").asText()).isEqualTo("aai-magdalena");
        assertThat(body.path("language").asText()).isEqualTo("german");
        assertThat(body.path("encoding").asText()).isEqualTo("pcm_s16le");
        assertThat(body.path("container").asText()).isEqualTo("wav");
        assertThat(result.contentType()).isEqualTo("audio/wav");
    }

    @Test
    void rawPcmKeepsItsRateAndAnyOtherFormatGoesAsTheEncoding() throws IOException {
        contentType = "audio/pcm;rate=24000;channels=1";

        LlmSpeechResult pcm = speechModel().synthesize(endpoint(), sentence(null, "pcm", Map.of()));
        JsonNode pcmBody = MAPPER.readTree(requestBody.get());
        speechModel().synthesize(endpoint(), sentence(null, "pcm_mulaw", Map.of()));
        JsonNode mulawBody = MAPPER.readTree(requestBody.get());

        assertThat(pcm.contentType()).isEqualTo("audio/pcm;rate=24000;channels=1");
        assertThat(pcmBody.path("encoding").asText()).isEqualTo("pcm_s16le");
        assertThat(pcmBody.has("container")).isFalse();
        assertThat(mulawBody.path("encoding").asText()).isEqualTo("pcm_mulaw");
    }

    @Test
    void aRefusedCallFailsWithTheStatusAndTheReasonButNotTheKey() {
        status = 422;
        contentType = "application/json";
        answer = """
                {"code":"voice_not_found","message":"Voice 'nova' was not found.","param":"voice_id",
                 "request_id":"r-1","retryable":false,"error":"Voice 'nova' was not found."}
                """.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> speechModel().synthesize(endpoint(), sentence("nova", null, Map.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("(422)")
                .hasMessageContaining("Voice 'nova' was not found.")
                .hasMessageNotContaining("test-key");
    }

    @Test
    void withoutABaseUrlTheUsHostIsCalled() {
        assertThat(AssemblyAiAnswer.baseUrl(new LlmModelEndpoint(null, "k"), AssemblyAiSpeechModel.DEFAULT_BASE_URL))
                .isEqualTo("https://tts.us.assemblyai.com");
        assertThat(AssemblyAiAnswer.baseUrl(new LlmModelEndpoint("https://tts.eu.assemblyai.com/", "k"),
                AssemblyAiSpeechModel.DEFAULT_BASE_URL)).isEqualTo("https://tts.eu.assemblyai.com");
    }

    @Test
    void theBundleHandsItOutForAssemblyAi() {
        try (AssemblyAiModelBundle bundle = new AssemblyAiModelBundle(new OkHttpClient(), MAPPER)) {
            LlmSpeechResult result = bundle.speechModelByProvider().get(AssemblyAiModelBundle.PROVIDER)
                    .synthesize(endpoint(), sentence(null, null, Map.of()));

            assertThat(bundle.speechModelByProvider()).containsOnlyKeys(AssemblyAiModelBundle.PROVIDER);
            assertThat(bundle.speech()).as("no model for the other providers").isEmpty();
            assertThat(result.audio()).containsExactly(MP3);
        }
    }
}

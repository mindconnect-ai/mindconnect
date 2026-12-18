package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.standard.TestJson;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the speech adapter sends to the endpoint and how it reads the audio and the errors back. */
class OpenAiSpeechModelTest {

    private static final ObjectMapper MAPPER = TestJson.MAPPER;
    private static final byte[] AUDIO = {1, 2, 3, 4};

    private HttpServer server;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile int responseCode = 200;
    private volatile byte[] responseBody = AUDIO;

    @BeforeEach
    void startServer() throws Exception {
        // Not on all interfaces: a process listening on 127.0.0.1 with the same port would get the calls.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/audio/speech", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getResponseHeaders().set("Content-Type", "audio/mpeg");
            exchange.sendResponseHeaders(responseCode, responseBody.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(responseBody);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sends_text_model_voice_and_the_passed_through_parameters() throws Exception {
        LlmSpeechResult result = model().synthesize(endpoint(), new LlmSpeechModelRequest("gpt-4o-mini-tts",
                "Hallo Tagebuch", "nova", null, new LlmParameterMap(Map.of("instructions", "warm", "speed", "1.2"))));

        assertThat(result.audio()).containsExactly(AUDIO);
        assertThat(result.contentType()).isEqualTo("audio/mpeg");
        assertThat(lastAuth.get()).isEqualTo("Bearer test-key");
        JsonNode body = MAPPER.readTree(lastBody.get());
        assertThat(body.path("model").asText()).isEqualTo("gpt-4o-mini-tts");
        assertThat(body.path("input").asText()).isEqualTo("Hallo Tagebuch");
        assertThat(body.path("voice").asText()).isEqualTo("nova");
        assertThat(body.path("response_format").asText()).isEqualTo("mp3");
        assertThat(body.path("instructions").asText()).isEqualTo("warm");
        assertThat(body.path("speed").asDouble()).isEqualTo(1.2);
    }

    @Test
    void without_voice_and_format_the_defaults_apply() throws Exception {
        model().synthesize(endpoint(), new LlmSpeechModelRequest("tts-1", "Hi", null, null, null));

        JsonNode body = MAPPER.readTree(lastBody.get());
        assertThat(body.path("voice").asText()).isEqualTo("alloy");
        assertThat(body.path("response_format").asText()).isEqualTo("mp3");
        assertThat(body.has("instructions")).isFalse();
    }

    @Test
    void a_provider_error_arrives_readable() {
        responseCode = 401;
        responseBody = "{\"error\":\"invalid key\"}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> model().synthesize(endpoint(),
                new LlmSpeechModelRequest("tts-1", "Hi", null, null, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("401")
                .hasMessageContaining("invalid key");
    }

    private OpenAiSpeechModel model() {
        return new OpenAiSpeechModel(new OkHttpClient(), MAPPER);
    }

    private LlmModelEndpoint endpoint() {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
    }
}

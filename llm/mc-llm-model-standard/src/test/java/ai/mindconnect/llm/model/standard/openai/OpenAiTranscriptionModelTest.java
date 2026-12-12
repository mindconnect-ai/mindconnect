package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.ArrayDeque;
import java.util.Queue;

/**
 * The OpenAI-compatible transcription adapter: what it puts into the
 * multipart body, how it reads the two answer shapes (JSON and plain text),
 * and that a provider error arrives readable.
 */
class OpenAiTranscriptionModelTest {

    private static final ObjectMapper MAPPER = TestJson.MAPPER;
    private static final byte[] AUDIO = "not really audio".getBytes(StandardCharsets.UTF_8);

    private HttpServer server;
    /** Set per call before answering — lets a test stage a 400 then a 200. */
    private final Queue<Runnable> responses = new ArrayDeque<>();
    private List<String> bodiesSeen;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile String responseBody = "{\"text\":\"hello\"}";
    private volatile int responseCode = 200;
    private volatile String responseType = "application/json";

    @BeforeEach
    void startServer() throws Exception {
        // Not on all interfaces: a process listening on 127.0.0.1 with the same port would get the calls.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/audio/transcriptions", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastBody.set(body);
            if (bodiesSeen != null) bodiesSeen.add(body);
            Runnable staged = responses.poll();
            if (staged != null) staged.run();
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", responseType);
            exchange.sendResponseHeaders(responseCode, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private LlmModelEndpoint endpoint() {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
    }

    private OpenAiTranscriptionModel transcriptionModel() {
        return new OpenAiTranscriptionModel(new OkHttpClient(), MAPPER);
    }

    private static LlmTranscriptionModelRequest recording() {
        return recording(null, null, Map.of());
    }

    private static LlmTranscriptionModelRequest recording(String language, String prompt, Map<String, Object> params) {
        return new LlmTranscriptionModelRequest("whisper-1", AUDIO, "speech.webm", "audio/webm", language, prompt,
                new LlmParameterMap(params));
    }

    @Test
    void theRecordingTravelsAsAFilePartNamedLikeTheUpload() {
        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording());

        assertThat(result.text()).isEqualTo("hello");
        assertThat(lastAuth.get()).isEqualTo("Bearer test-key");
        assertThat(lastBody.get())
                .contains("name=\"model\"").contains("whisper-1")
                .contains("name=\"response_format\"").contains("json")
                .contains("name=\"file\"").contains("filename=\"speech.webm\"")
                .contains("not really audio");
    }

    @Test
    void theResolvedLanguagePromptAndTemperatureReachTheForm() {
        Map<String, String> fields = transcriptionModel()
                .formFields(recording("de", "Mindconnect", Map.of("temperature", "0.2")), "json");

        assertThat(fields).containsEntry("language", "de")
                .containsEntry("prompt", "Mindconnect")
                .containsEntry("temperature", "0.2");
    }

    @Test
    void withoutALanguageAnywhereTheFieldIsOmittedSoTheModelDetectsIt() {
        Map<String, String> fields = transcriptionModel().formFields(recording(), "json");

        assertThat(fields).doesNotContainKey("language").doesNotContainKey("prompt");
    }

    @Test
    void verboseJsonCarriesLanguageAndDuration() {
        responseBody = "{\"text\":\"Guten Tag\",\"language\":\"german\",\"duration\":2.5,"
                + "\"usage\":{\"input_tokens\":14,\"output_tokens\":3}}";

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording());

        assertThat(result.text()).isEqualTo("Guten Tag");
        assertThat(result.language()).isEqualTo("german");
        assertThat(result.durationSeconds()).isEqualTo(2.5);
        assertThat(result.inputTokens()).isEqualTo(14);
        assertThat(result.outputTokens()).isEqualTo(3);
    }

    @Test
    void aTextResponseFormatIsTakenAsTheTranscriptItself() {
        responseBody = "  Plain spoken words.\n";
        LlmTranscriptionResult result = transcriptionModel()
                .transcribe(endpoint(), recording(null, null, Map.of("response_format", "text")));

        assertThat(result.text()).isEqualTo("Plain spoken words.");
        assertThat(result.language()).isNull();
    }

    @Test
    void aProviderErrorNamesStatusAndBody() {
        responseCode = 401;
        responseBody = "{\"error\":{\"message\":\"Incorrect API key\"}}";

        assertThatThrownBy(() -> transcriptionModel().transcribe(endpoint(), recording()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("401")
                .hasMessageContaining("Incorrect API key");
    }

    @Test
    void aKeylessLocalServerGetsNoAuthorizationHeader() {
        LlmModelEndpoint local = new LlmModelEndpoint(endpoint().baseUrl(), null);

        transcriptionModel().transcribe(local, recording());

        assertThat(lastAuth.get()).isNull();
    }

    @Test
    void anEventStreamArrivesAsDeltasAndOneFinalText() {
        responseType = "text/event-stream";
        responseBody = """
                data: {"type":"transcript.text.delta","delta":"Guten"}

                data: {"type":"transcript.text.delta","delta":" Tag"}

                data: {"type":"transcript.text.done","text":"Guten Tag",\
                "usage":{"input_tokens":49,"output_tokens":21}}

                data: [DONE]
                """;
        List<String> deltas = new ArrayList<>();

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording(), deltas::add);

        assertThat(deltas).containsExactly("Guten", " Tag");
        assertThat(result.text()).as("the done frame is the authority").isEqualTo("Guten Tag");
        assertThat(result.inputTokens()).isEqualTo(49);
        assertThat(lastBody.get()).contains("name=\"stream\"");
    }

    @Test
    void aModelThatCannotStreamStillCallsTheConsumerOnce() {
        responseBody = "{\"text\":\"one piece\"}";
        List<String> deltas = new ArrayList<>();

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording(), deltas::add);

        // whisper-1 ignores the stream field and answers with JSON — the
        // caller's handling must not depend on which model served.
        assertThat(deltas).containsExactly("one piece");
        assertThat(result.text()).isEqualTo("one piece");
    }

    @Test
    void withoutAConsumerNothingAsksForAStream() {
        transcriptionModel().transcribe(endpoint(), recording());

        assertThat(lastBody.get()).doesNotContain("name=\"stream\"");
    }

    @Test
    void aBrokenStreamKeepsTheWordsThatArrived() {
        responseType = "text/event-stream";
        responseBody = """
                data: {"type":"transcript.text.delta","delta":"half a"}

                data: {"type":"transcript.text.delta","delta":" sentence"}
                """;
        List<String> deltas = new ArrayList<>();

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording(), deltas::add);

        assertThat(result.text()).isEqualTo("half a sentence");
        assertThat(deltas).hasSize(2);
    }

    @Test
    void anEndpointThatRefusesTheStreamFieldIsAskedAgainWithoutIt() {
        // First call: 400, as a server that validates its form strictly
        // answers an unknown field. Second call must arrive without it.
        List<String> bodies = new ArrayList<>();
        responses.add(() -> { responseCode = 400; responseBody = "{\"error\":\"unknown field stream\"}"; });
        responses.add(() -> { responseCode = 200; responseBody = "{\"text\":\"asked again\"}"; });
        bodiesSeen = bodies;
        List<String> deltas = new ArrayList<>();

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(), recording(), deltas::add);

        assertThat(result.text()).isEqualTo("asked again");
        assertThat(bodies).hasSize(2);
        assertThat(bodies.get(0)).contains("name=\"stream\"");
        assertThat(bodies.get(1)).as("the retry drops the field").doesNotContain("name=\"stream\"");
        assertThat(deltas).containsExactly("asked again");
    }

    private static LlmTranscriptionModelRequest recordingWith(String model, Map<String, Object> params) {
        return new LlmTranscriptionModelRequest(model, AUDIO, "speech.webm", "audio/webm", null, null,
                new LlmParameterMap(params));
    }

    @Test
    void aWhisperModelIsAskedForSegmentsAndTheirNoSpeechAndLogProbabilitiesBecomeTheConfidence() {
        responseBody = "{\"text\":\"Untertitel\",\"segments\":["
                + "{\"no_speech_prob\":0.5,\"avg_logprob\":0.0},{\"no_speech_prob\":0.0,\"avg_logprob\":-0.6931}]}";

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(),
                recordingWith("whisper-large-v3", Map.of()));

        assertThat(lastBody.get()).contains("verbose_json").doesNotContain("include[]");
        assertThat(result.text()).isEqualTo("Untertitel");
        assertThat(result.confidence()).isCloseTo(0.5, within(0.001));
    }

    @Test
    void aGpt4oTranscribeModelIsAskedForTokenLogProbabilitiesAndTheirMeanBecomesTheConfidence() {
        responseBody = "{\"text\":\"Ja\",\"logprobs\":[{\"token\":\"J\",\"logprob\":0.0},"
                + "{\"token\":\"a\",\"logprob\":-1.3863}]}";

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(),
                recordingWith("gpt-4o-mini-transcribe", Map.of()));

        assertThat(lastBody.get()).contains("name=\"include[]\"").contains("logprobs")
                .doesNotContain("verbose_json");
        assertThat(result.confidence()).isCloseTo(0.5, within(0.001));
    }

    @Test
    void anotherModelOrAnOwnResponseFormatOrAStreamAsksForNothingAndHasNoConfidence() {
        responseBody = "{\"text\":\"hello\"}";
        assertThat(transcriptionModel().transcribe(endpoint(), recordingWith("parakeet", Map.of())).confidence())
                .isNull();
        assertThat(lastBody.get()).doesNotContain("verbose_json").doesNotContain("include[]");

        responseBody = "hello";
        LlmTranscriptionResult text = transcriptionModel().transcribe(endpoint(),
                recordingWith("whisper-1", Map.of("response_format", "text")));
        assertThat(lastBody.get()).as("the config's own format stays").doesNotContain("verbose_json");
        assertThat(text.text()).isEqualTo("hello");
        assertThat(text.confidence()).isNull();

        responseBody = "{\"text\":\"hello\"}";
        transcriptionModel().transcribe(endpoint(), recordingWith("gpt-4o-transcribe", Map.of()), delta -> { });
        assertThat(lastBody.get()).as("a stream is not asked for log probabilities").doesNotContain("include[]");
    }

    @Test
    void anEndpointThatRefusesWhatTheConfidenceNeedsIsAskedAgainWithoutIt() {
        List<String> bodies = new ArrayList<>();
        responses.add(() -> { responseCode = 400; responseBody = "{\"error\":\"unknown format\"}"; });
        responses.add(() -> { responseCode = 200; responseBody = "{\"text\":\"asked again\"}"; });
        bodiesSeen = bodies;

        LlmTranscriptionResult result = transcriptionModel().transcribe(endpoint(),
                recordingWith("faster-whisper-small", Map.of()));

        assertThat(result.text()).isEqualTo("asked again");
        assertThat(result.confidence()).isNull();
        assertThat(bodies.get(1)).doesNotContain("verbose_json");
    }

    @Test
    void aRefusalThatIsNotAboutTheStreamStillFails() {
        responseCode = 401;
        responseBody = "{\"error\":{\"message\":\"Incorrect API key\"}}";

        assertThatThrownBy(() -> transcriptionModel().transcribe(endpoint(), recording(), d -> { }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("401");
    }
}

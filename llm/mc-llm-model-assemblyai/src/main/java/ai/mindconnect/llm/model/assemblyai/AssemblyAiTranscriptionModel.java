package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Speech-to-text against AssemblyAI's pre-recorded API: the recording's bytes go to
 * {@code POST {baseUrl}/v2/upload}, a transcript of the returned URL is asked for with
 * {@code POST {baseUrl}/v2/transcript}, and {@code GET {baseUrl}/v2/transcript/{id}} is read as
 * {@link TranscriptPolling} says until its status is {@code completed} or {@code error}. The base URL
 * decides the region: {@code https://api.eu.assemblyai.com} keeps the processing in the EU.
 *
 * <p>The config's model goes into {@code speech_models}; none lets AssemblyAI choose. A language is
 * sent as {@code language_code} ({@code en-US} as {@code en_us}); without one AssemblyAI detects it.
 * AssemblyAI's {@code confidence}, between 0 and 1, is taken as it is. The key goes in the
 * {@code authorization} header without a scheme, as AssemblyAI wants it. Every failure — an error
 * status, a transcript that ended in {@code error}, one not done in time — is an
 * {@link IllegalStateException} naming AssemblyAI's reason, as the port says.
 */
public final class AssemblyAiTranscriptionModel implements LlmTranscriptionModel {

    /** Where the API lives when the endpoint names no base URL: AssemblyAI's US region. */
    public static final String DEFAULT_BASE_URL = "https://api.assemblyai.com";

    private static final Logger log = LoggerFactory.getLogger(AssemblyAiTranscriptionModel.class);
    private static final MediaType OCTET_STREAM = MediaType.get("application/octet-stream");
    private static final MediaType JSON = MediaType.get("application/json");
    private static final int MAX_REASON_CHARS = 300;

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final TranscriptPolling polling;

    public AssemblyAiTranscriptionModel(OkHttpClient httpClient, ObjectMapper objectMapper, TranscriptPolling polling) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.polling = polling;
    }

    @Override
    public LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request) {
        String baseUrl = baseUrl(endpoint);
        long start = System.currentTimeMillis();
        String uploadUrl = send(endpoint, "upload", new Request.Builder()
                .url(baseUrl + "/v2/upload")
                .post(RequestBody.create(request.audio(), OCTET_STREAM)))
                .path("upload_url").asText(null);
        if (uploadUrl == null) throw new IllegalStateException("AssemblyAI upload answered without an upload_url");
        String transcriptId = send(endpoint, "transcript", new Request.Builder()
                .url(baseUrl + "/v2/transcript")
                .post(RequestBody.create(transcriptRequest(uploadUrl, request), JSON)))
                .path("id").asText(null);
        if (transcriptId == null) throw new IllegalStateException("AssemblyAI transcript answered without an id");
        LlmTranscriptionResult result = result(awaitCompletion(endpoint, baseUrl, transcriptId));
        log.debug("Transcribed {} bytes with AssemblyAI {} in {} ms ({} characters, confidence {})",
                request.audio().length, request.model(), System.currentTimeMillis() - start,
                result.text().length(), result.confidence());
        return result;
    }

    /** The body of the transcript request. Package-private so a test can read it. */
    String transcriptRequest(String uploadUrl, LlmTranscriptionModelRequest request) {
        ObjectNode body = objectMapper.createObjectNode().put("audio_url", uploadUrl);
        if (request.model() != null && !request.model().isBlank()) {
            body.putArray("speech_models").add(request.model().strip());
        }
        if (request.language() != null && !request.language().isBlank()) {
            body.put("language_code", request.language().strip().toLowerCase(Locale.ROOT).replace('-', '_'));
        } else {
            body.put("language_detection", true);
        }
        return body.toString();
    }

    private JsonNode awaitCompletion(LlmModelEndpoint endpoint, String baseUrl, String transcriptId) {
        Instant deadline = Instant.now().plus(polling.timeout());
        Duration wait = polling.firstWait();
        while (true) {
            pause(wait);
            JsonNode transcript = send(endpoint, "transcript status", new Request.Builder()
                    .url(baseUrl + "/v2/transcript/" + transcriptId).get());
            String status = transcript.path("status").asText("");
            if ("completed".equals(status)) return transcript;
            if ("error".equals(status)) {
                throw new IllegalStateException("AssemblyAI transcription failed: "
                        + transcript.path("error").asText("no reason given"));
            }
            if (!Instant.now().isBefore(deadline)) {
                throw new IllegalStateException("AssemblyAI transcript " + transcriptId + " was not done within "
                        + polling.timeout().toSeconds() + " s (status " + status + ")");
            }
            wait = polling.after(wait);
        }
    }

    /** One call; its JSON answer, or the failure with AssemblyAI's reason. The key goes into the header only. */
    private JsonNode send(LlmModelEndpoint endpoint, String step, Request.Builder request) {
        if (endpoint.apiKey() != null && !endpoint.apiKey().isBlank()) {
            request.header("authorization", endpoint.apiKey());
        }
        try (Response response = httpClient.newCall(request.build()).execute()) {
            String payload = response.body() != null ? response.body().string() : "";
            if (!response.isSuccessful()) {
                throw new IllegalStateException("AssemblyAI " + step + " call failed (" + response.code() + "): "
                        + reason(payload));
            }
            return objectMapper.readTree(payload);
        } catch (IOException e) {
            throw new IllegalStateException("AssemblyAI " + step + " call failed: " + e.getMessage(), e);
        }
    }

    private LlmTranscriptionResult result(JsonNode transcript) {
        String language = transcript.path("language_code").isTextual() ? transcript.path("language_code").asText() : null;
        Double duration = transcript.path("audio_duration").isNumber() ? transcript.path("audio_duration").asDouble() : null;
        return new LlmTranscriptionResult(transcript.path("text").asText(""), language, duration, 0, 0,
                confidence(transcript));
    }

    /** AssemblyAI's own confidence, already from 0 (unsure) to 1 (sure); {@code null} when it gives none. */
    static Double confidence(JsonNode transcript) {
        JsonNode confidence = transcript.path("confidence");
        return confidence.isNumber() ? Math.max(0, Math.min(1, confidence.asDouble())) : null;
    }

    /** What the error body says: its {@code error}, else a problem's {@code detail}, else the body on one line. */
    private String reason(String payload) {
        String reason;
        try {
            JsonNode body = objectMapper.readTree(payload);
            reason = body.path("error").isTextual() ? body.path("error").asText()
                    : body.path("detail").isTextual() ? body.path("detail").asText() : payload;
        } catch (IOException e) {
            reason = payload;
        }
        String oneLine = reason == null || reason.isBlank() ? "(no body)" : reason.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_REASON_CHARS ? oneLine : oneLine.substring(0, MAX_REASON_CHARS) + "…";
    }

    private static String baseUrl(LlmModelEndpoint endpoint) {
        String baseUrl = endpoint.baseUrl() == null || endpoint.baseUrl().isBlank()
                ? DEFAULT_BASE_URL : endpoint.baseUrl().strip();
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private static void pause(Duration wait) {
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for an AssemblyAI transcript", e);
        }
    }
}

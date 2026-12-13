package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Speech-to-text against AssemblyAI's Sync STT API, made for short audio such as one spoken utterance:
 * one {@code POST {baseUrl}/v1/transcribe} with the recording as the multipart part {@code audio} and the
 * model in the {@code X-AAI-Model} header answers with the transcript. A language goes as
 * {@code language_codes} into the JSON part {@code config}; without one AssemblyAI steers toward none and
 * reports no language. The base URL decides the region: {@code https://sync.eu.assemblyai.com} keeps the
 * processing in the EU. Every failure is an {@link IllegalStateException} naming AssemblyAI's reason.
 */
public final class AssemblyAiSyncTranscriptionModel implements LlmTranscriptionModel {

    /** Where the API lives when the endpoint names no base URL: AssemblyAI's global sync endpoint. */
    public static final String DEFAULT_BASE_URL = "https://sync.assemblyai.com";

    /** The models the Sync STT API serves; every other model name goes to the pre-recorded API. */
    public static final Set<String> MODELS = Set.of("universal-3-6-pro");

    private static final Logger log = LoggerFactory.getLogger(AssemblyAiSyncTranscriptionModel.class);
    private static final MediaType OCTET_STREAM = MediaType.get("application/octet-stream");
    private static final MediaType JSON = MediaType.get("application/json");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public AssemblyAiSyncTranscriptionModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public static boolean serves(String model) {
        return model != null && MODELS.contains(model.strip());
    }

    @Override
    public LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request) {
        long start = System.currentTimeMillis();
        MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("audio", request.filename() == null ? "audio" : request.filename(),
                        RequestBody.create(request.audio(), audioType(request.contentType())));
        if (request.language() != null && !request.language().isBlank()) {
            body.addFormDataPart("config", null, RequestBody.create(config(request.language()), JSON));
        }
        Request.Builder call = new Request.Builder()
                .url(AssemblyAiAnswer.baseUrl(endpoint, DEFAULT_BASE_URL) + "/v1/transcribe")
                .header("X-AAI-Model", request.model().strip())
                .post(body.build());
        if (endpoint.apiKey() != null && !endpoint.apiKey().isBlank()) {
            call.header("Authorization", endpoint.apiKey());
        }
        LlmTranscriptionResult result = result(send(call.build()));
        log.debug("Transcribed {} bytes with AssemblyAI sync {} in {} ms ({} characters, confidence {})",
                request.audio().length, request.model(), System.currentTimeMillis() - start,
                result.text().length(), result.confidence());
        return result;
    }

    /** The {@code config} part for a language ({@code en-UK} as {@code en_uk}). Package-private so a test can read it. */
    String config(String language) {
        var config = objectMapper.createObjectNode();
        config.putArray("language_codes").add(language.strip().toLowerCase(Locale.ROOT).replace('-', '_'));
        return config.toString();
    }

    private JsonNode send(Request request) {
        try (Response response = httpClient.newCall(request).execute()) {
            String payload = response.body() != null ? response.body().string() : "";
            if (!response.isSuccessful()) {
                throw new IllegalStateException("AssemblyAI sync transcription failed (" + response.code() + "): "
                        + AssemblyAiAnswer.reason(objectMapper, payload));
            }
            return objectMapper.readTree(payload);
        } catch (IOException e) {
            throw new IllegalStateException("AssemblyAI sync transcription failed: " + e.getMessage(), e);
        }
    }

    private static LlmTranscriptionResult result(JsonNode transcript) {
        Double duration = transcript.path("audio_duration_ms").isNumber()
                ? transcript.path("audio_duration_ms").asDouble() / 1000 : null;
        return new LlmTranscriptionResult(transcript.path("text").asText(""), null, duration, 0, 0,
                AssemblyAiAnswer.confidence(transcript));
    }

    private static MediaType audioType(String contentType) {
        MediaType type = contentType == null ? null : MediaType.parse(contentType);
        return type == null ? OCTET_STREAM : MediaType.get(type.type() + "/" + type.subtype());
    }
}

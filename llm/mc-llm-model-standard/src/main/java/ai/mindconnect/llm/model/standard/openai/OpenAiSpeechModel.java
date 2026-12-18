package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.standard.LlmHttpError;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Text to speech against the OpenAI-compatible endpoint,
 * {@code POST {baseUrl}/v1/audio/speech} with a JSON body, answered with the
 * encoded audio. Voice and format come resolved on the request, else
 * {@code alloy} and {@code mp3}; {@code instructions} and {@code speed} pass
 * through from its additional parameters when set.
 */
public final class OpenAiSpeechModel implements LlmSpeechModel {

    private static final Logger log = LoggerFactory.getLogger(OpenAiSpeechModel.class);
    private static final MediaType JSON = MediaType.get("application/json");
    /** A sentence takes a second or two; a minute means the endpoint went quiet. */
    private static final Duration CALL_TIMEOUT = Duration.ofMinutes(1);

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenAiSpeechModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public LlmSpeechResult synthesize(LlmModelEndpoint endpoint, LlmSpeechModelRequest request) {
        String format = request.format() != null ? request.format() : "mp3";
        Request.Builder http = new Request.Builder()
                .url(endpoint.baseUrl() + "/v1/audio/speech")
                .post(RequestBody.create(body(request, format), JSON));
        // A local server usually takes no key; sending an empty bearer breaks some of them.
        if (endpoint.apiKey() != null && !endpoint.apiKey().isBlank()) {
            http.header("Authorization", "Bearer " + endpoint.apiKey());
        }
        long start = System.currentTimeMillis();
        try (Response response = httpClient.newBuilder().callTimeout(CALL_TIMEOUT).build()
                .newCall(http.build()).execute()) {
            byte[] payload = response.body() != null ? response.body().bytes() : new byte[0];
            if (!response.isSuccessful()) {
                throw new IllegalStateException("Speech call failed (" + response.code() + "): "
                        + LlmHttpError.compact(new String(payload, StandardCharsets.UTF_8)));
            }
            log.debug("Spoke {} characters with {} in {} ms ({} bytes)", request.text().length(), request.model(),
                    System.currentTimeMillis() - start, payload.length);
            return new LlmSpeechResult(payload, contentType(response.header("content-type"), format));
        } catch (IOException e) {
            throw new IllegalStateException("Speech call to " + endpoint.baseUrl() + " failed: " + e.getMessage(), e);
        }
    }

    /** The JSON body. Package-private so a test can read it back. */
    String body(LlmSpeechModelRequest request, String format) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("model", request.model());
        fields.put("input", request.text());
        fields.put("voice", request.voice() != null ? request.voice() : "alloy");
        fields.put("response_format", format);
        String instructions = request.additionalParams().text("instructions");
        if (instructions != null) fields.put("instructions", instructions);
        String speed = request.additionalParams().text("speed");
        if (speed != null) fields.put("speed", Double.parseDouble(speed));
        try {
            return objectMapper.writeValueAsString(fields);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the speech request", e);
        }
    }

    /** The provider's media type when it names an audio one, else the one the format implies. */
    private static String contentType(String header, String format) {
        if (header != null && header.startsWith("audio/")) {
            int semicolon = header.indexOf(';');
            return semicolon < 0 ? header : header.substring(0, semicolon).trim();
        }
        return switch (format) {
            case "opus" -> "audio/ogg";
            case "aac" -> "audio/aac";
            case "flac" -> "audio/flac";
            case "wav" -> "audio/wav";
            case "pcm" -> "audio/pcm";
            default -> "audio/mpeg";
        };
    }
}

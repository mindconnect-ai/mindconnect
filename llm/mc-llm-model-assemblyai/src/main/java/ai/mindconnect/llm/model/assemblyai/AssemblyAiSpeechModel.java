package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmSpeechModelRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Text to speech against AssemblyAI's HTTP API: one {@code POST {baseUrl}/v1/speech} with a JSON body
 * answers with the whole clip ({@code "stream": false}), so a failure is an error status rather than a cut
 * body. The model goes as {@code model_id}, the voice as {@code voice_id} (such as {@code aai-magdalena}),
 * the config's {@code language} as AssemblyAI's full language name (such as {@code german}). The format is
 * {@code mp3} unless the request names another: {@code wav} and {@code pcm} become 16-bit PCM in a WAV
 * container or raw, any other name goes to AssemblyAI as its encoding. There is no global host: without
 * a base URL the US one is called, {@code https://tts.eu.assemblyai.com} keeps the processing in the EU.
 * Every failure is an {@link IllegalStateException} naming AssemblyAI's reason.
 */
public final class AssemblyAiSpeechModel implements LlmSpeechModel {

    /** Where the API lives when the endpoint names no base URL: AssemblyAI's US host. */
    public static final String DEFAULT_BASE_URL = "https://tts.us.assemblyai.com";

    private static final Logger log = LoggerFactory.getLogger(AssemblyAiSpeechModel.class);
    private static final MediaType JSON = MediaType.get("application/json");
    /** A sentence takes a second or two; a minute means the endpoint went quiet. */
    private static final Duration CALL_TIMEOUT = Duration.ofMinutes(1);

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public AssemblyAiSpeechModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public LlmSpeechResult synthesize(LlmModelEndpoint endpoint, LlmSpeechModelRequest request) {
        String format = request.format() != null ? request.format().strip().toLowerCase(Locale.ROOT) : "mp3";
        Request.Builder call = new Request.Builder()
                .url(AssemblyAiAnswer.baseUrl(endpoint, DEFAULT_BASE_URL) + "/v1/speech")
                .post(RequestBody.create(body(request, format), JSON));
        if (endpoint.apiKey() != null && !endpoint.apiKey().isBlank()) {
            call.header("Authorization", endpoint.apiKey());
        }
        long start = System.currentTimeMillis();
        try (Response response = httpClient.newBuilder().callTimeout(CALL_TIMEOUT).build()
                .newCall(call.build()).execute()) {
            byte[] payload = response.body() != null ? response.body().bytes() : new byte[0];
            if (!response.isSuccessful()) {
                throw new IllegalStateException("AssemblyAI speech failed (" + response.code() + "): "
                        + AssemblyAiAnswer.reason(objectMapper, new String(payload, StandardCharsets.UTF_8)));
            }
            log.debug("Spoke {} characters with AssemblyAI {} in {} ms ({} bytes)", request.text().length(),
                    request.model(), System.currentTimeMillis() - start, payload.length);
            return new LlmSpeechResult(payload, contentType(response.header("Content-Type"), format));
        } catch (IOException e) {
            throw new IllegalStateException("AssemblyAI speech failed: " + e.getMessage(), e);
        }
    }

    /** The JSON body. Package-private so a test can read it back. */
    String body(LlmSpeechModelRequest request, String format) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("text", request.text());
        putIfSet(body, "model_id", request.model());
        putIfSet(body, "voice_id", request.voice());
        putIfSet(body, "language", request.additionalParams().text("language"));
        switch (format) {
            case "wav" -> body.put("encoding", "pcm_s16le").put("container", "wav");
            case "pcm" -> body.put("encoding", "pcm_s16le");
            default -> body.put("encoding", format);
        }
        body.put("stream", false);
        return body.toString();
    }

    private static void putIfSet(ObjectNode body, String field, String value) {
        if (value != null && !value.isBlank()) body.put(field, value.strip());
    }

    /** AssemblyAI's media type when it names an audio one, its rate included for raw PCM; else the format's. */
    private static String contentType(String header, String format) {
        if (header != null && header.startsWith("audio/")) return header;
        return switch (format) {
            case "wav" -> "audio/wav";
            case "pcm" -> "audio/pcm";
            default -> "audio/mpeg";
        };
    }
}

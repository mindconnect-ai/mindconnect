package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.LlmHttpError;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmParameterMap;
import ai.mindconnect.llm.model.api.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.api.port.out.LlmTranscriptionModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Speech-to-text against the OpenAI-compatible transcription endpoint,
 * {@code POST {baseUrl}/v1/audio/transcriptions} as {@code multipart/form-data}.
 * Works for OpenAI's own Whisper and transcribe models, for Groq, and for a
 * local faster-whisper server — the base URL decides.
 *
 * <p>The audio is forwarded as the uploaded file's bytes; the provider sniffs
 * the container from the file name, which is why
 * {@link LlmTranscriptionModelRequest#filename()} carries an extension.
 *
 * <p>Language and prompt come resolved on the request; the other extras —
 * {@code temperature}, {@code response_format}, {@code stream} — travel in its
 * additional parameters.
 */
public final class OpenAiTranscriptionModel implements LlmTranscriptionModel {

    private static final Logger log = LoggerFactory.getLogger(OpenAiTranscriptionModel.class);
    private static final MediaType OCTET_STREAM = MediaType.get("application/octet-stream");

    /**
     * How long one transcription may take. The shared client deliberately has
     * no read timeout — it also carries the chat's SSE streams, which must
     * stay open — but a job that runs on the task queue needs an end: an
     * endpoint that accepts the connection and then goes quiet would
     * otherwise hold a worker and leave the task running for ever. Generous,
     * because transcription is slow: a long recording takes minutes.
     */
    private static final Duration CALL_TIMEOUT = Duration.ofMinutes(15);

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenAiTranscriptionModel(OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request) {
        return transcribe(endpoint, request, null);
    }

    /**
     * Transcribes, and hands over the text as it forms when the model can do
     * that. Asking costs nothing: the {@code stream} field is added only when
     * somebody is listening, a model that cannot stream ignores it and
     * answers with plain JSON, and the answer's content type says which of
     * the two arrived. A config can opt out with {@code stream=off} for a
     * server that refuses fields it does not know.
     */
    @Override
    public LlmTranscriptionResult transcribe(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request,
                                             Consumer<String> onDelta) {
        String baseUrl = endpoint.baseUrl();
        LlmParameterMap params = request.additionalParams();
        String responseFormat = param(params, "response_format", "json");
        String stream = param(params, "stream", "auto");
        boolean askForStream = onDelta != null
                && !"off".equalsIgnoreCase(stream) && !"false".equalsIgnoreCase(stream);

        long start = System.currentTimeMillis();
        try (Response response = call(endpoint, request, responseFormat, askForStream).execute()) {
            if (!response.isSuccessful()) {
                // Not every endpoint that speaks this API knows the stream
                // field. One that rejects it says 400 — worth asking again
                // without it before giving up, since the field was our idea,
                // not the caller's. A config can skip this with stream=off.
                if (askForStream && response.code() == 400) {
                    log.debug("Endpoint {} refused the stream field; asking again without it", baseUrl);
                    return transcribeWithoutStream(endpoint, request, responseFormat, onDelta);
                }
                throw failed(response);
            }
            LlmTranscriptionResult result = streamed(response)
                    ? readStream(response, onDelta)
                    : readWhole(response, responseFormat, onDelta);
            log.debug("Transcribed {} bytes with {} in {} ms ({} characters{})",
                    request.audio().length, request.model(), System.currentTimeMillis() - start,
                    result.text().length(), streamed(response) ? ", streamed" : "");
            return result;
        } catch (IOException e) {
            throw new IllegalStateException("Transcription call to " + baseUrl + " failed: "
                    + e.getMessage(), e);
        }
    }

    /** The same call once more, this time as a plain batch request. */
    private LlmTranscriptionResult transcribeWithoutStream(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request,
                                                        String responseFormat,
                                                        Consumer<String> onDelta) throws IOException {
        try (Response response = call(endpoint, request, responseFormat, false).execute()) {
            if (!response.isSuccessful()) throw failed(response);
            return readWhole(response, responseFormat, onDelta);
        }
    }

    /** One call with this adapter's own deadline on the shared client. */
    private Call call(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request, String responseFormat,
                      boolean askForStream) {
        Request.Builder http = new Request.Builder()
                .url(endpoint.baseUrl() + "/v1/audio/transcriptions")
                .post(multipartBody(request, responseFormat, askForStream));
        // A local server usually takes no key; sending an empty bearer breaks some of them.
        if (endpoint.apiKey() != null && !endpoint.apiKey().isBlank()) {
            http.header("Authorization", "Bearer " + endpoint.apiKey());
        }
        return httpClient.newBuilder().callTimeout(CALL_TIMEOUT).build().newCall(http.build());
    }

    private static IllegalStateException failed(Response response) throws IOException {
        String payload = response.body() != null ? response.body().string() : "";
        return new IllegalStateException("Transcription call failed (" + response.code() + "): "
                + LlmHttpError.compact(payload));
    }

    /** The request body. Package-private so a test can read the parts back. */
    MultipartBody multipartBody(LlmTranscriptionModelRequest request, String responseFormat, boolean askForStream) {
        MultipartBody.Builder builder = new MultipartBody.Builder().setType(MultipartBody.FORM);
        Map<String, String> fields = formFields(request, responseFormat);
        if (askForStream) fields.put("stream", "true");
        fields.forEach(builder::addFormDataPart);
        MediaType mediaType = request.contentType() == null ? OCTET_STREAM
                : MediaType.parse(request.contentType());
        builder.addFormDataPart("file", request.filename(),
                RequestBody.create(request.audio(), mediaType == null ? OCTET_STREAM : mediaType));
        return builder.build();
    }

    /**
     * The non-file form fields, in a stable order. Language and prompt are
     * omitted when the request has none, which lets the model detect the
     * language itself.
     */
    Map<String, String> formFields(LlmTranscriptionModelRequest request, String responseFormat) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("model", request.model());
        fields.put("response_format", responseFormat);
        if (request.language() != null) fields.put("language", request.language());
        if (request.prompt() != null) fields.put("prompt", request.prompt());

        String temperature = request.additionalParams().text("temperature");
        if (temperature != null) fields.put("temperature", temperature);

        return fields;
    }

    private static String param(LlmParameterMap params, String key, String fallback) {
        String value = params.text(key);
        return value != null ? value : fallback;
    }

    /** Did the provider answer with an event stream rather than one document? */
    private static boolean streamed(Response response) {
        String type = response.header("content-type");
        return type != null && type.toLowerCase(Locale.ROOT).startsWith("text/event-stream");
    }

    /**
     * One document: parsed as before, and handed to a listening caller in a
     * single piece so its handling does not depend on the model.
     */
    private LlmTranscriptionResult readWhole(Response response, String responseFormat,
                                          Consumer<String> onDelta) throws IOException {
        String payload = response.body() != null ? response.body().string() : "";
        LlmTranscriptionResult result = parse(payload, responseFormat);
        if (onDelta != null && result.text() != null && !result.text().isEmpty()) {
            onDelta.accept(result.text());
        }
        return result;
    }

    /**
     * The event stream: {@code transcript.text.delta} frames as the words
     * form, {@code transcript.text.done} with the whole text and the usage.
     * The done frame is the authority; the deltas are what a caller shows
     * while waiting for it.
     */
    private LlmTranscriptionResult readStream(Response response, Consumer<String> onDelta)
            throws IOException {
        StringBuilder assembled = new StringBuilder();
        LlmTranscriptionResult done = null;
        try (BufferedReader reader = new BufferedReader(response.body().charStream())) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring("data:".length()).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) continue;

                JsonNode frame = objectMapper.readTree(data);
                String type = frame.path("type").asText("");
                if ("transcript.text.delta".equals(type)) {
                    String delta = frame.path("delta").asText("");
                    if (delta.isEmpty()) continue;
                    assembled.append(delta);
                    if (onDelta != null) onDelta.accept(delta);
                } else if ("transcript.text.done".equals(type)) {
                    JsonNode usage = frame.path("usage");
                    done = new LlmTranscriptionResult(frame.path("text").asText(""), null, null,
                            usage.path("input_tokens").asInt(0),
                            usage.path("output_tokens").asInt(0));
                }
            }
        }
        // No done frame — the stream broke off. What arrived is still a
        // transcript, and saying so beats throwing away the words.
        return done != null ? done : LlmTranscriptionResult.of(assembled.toString());
    }

    private LlmTranscriptionResult parse(String payload, String responseFormat) {
        // text / srt / vtt answer with a bare body, not with JSON.
        if (!"json".equals(responseFormat) && !"verbose_json".equals(responseFormat)) {
            return LlmTranscriptionResult.of(payload.trim());
        }
        try {
            JsonNode root = objectMapper.readTree(payload);
            String text = root.path("text").asText("");
            String language = root.hasNonNull("language") ? root.path("language").asText() : null;
            Double duration = root.hasNonNull("duration") ? root.path("duration").asDouble() : null;
            JsonNode usage = root.path("usage");
            return new LlmTranscriptionResult(text, language, duration,
                    usage.path("input_tokens").asInt(0), usage.path("output_tokens").asInt(0));
        } catch (IOException e) {
            log.warn("Could not parse the transcription response as JSON; using the raw body");
            return LlmTranscriptionResult.of(payload.trim());
        }
    }
}

package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.LlmHttpError;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmTranscriptionModelRequest;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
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
 *
 * <p>How sure the model is ({@link LlmTranscriptionResult#confidence()}) is asked for where it costs
 * nothing else: on a call that does not stream and whose config sets no {@code response_format} of its
 * own. A Whisper model is asked for {@code verbose_json}, whose segments carry {@code no_speech_prob}
 * and {@code avg_logprob}; the confidence is the mean over the segments of
 * {@code (1 - no_speech_prob) * exp(avg_logprob)}. A {@code gpt-4o…-transcribe} model is asked for its
 * token log probabilities ({@code include[]=logprobs}, with {@code json}); the confidence is
 * {@code exp} of their mean. Other models are not asked. An endpoint that refuses what was asked for
 * with a 400 is asked again without it.
 */
public final class OpenAiTranscriptionModel implements LlmTranscriptionModel {

    private static final Logger log = LoggerFactory.getLogger(OpenAiTranscriptionModel.class);
    private static final MediaType OCTET_STREAM = MediaType.get("application/octet-stream");

    /**
     * How long one transcription may take at most. Generous, because
     * transcription is slow: a long recording takes minutes.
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
        ConfidenceAsk confidence = askForStream || params.text("response_format") != null
                ? ConfidenceAsk.NONE : ConfidenceAsk.of(request.model());

        long start = System.currentTimeMillis();
        try (Response response = call(endpoint, request, confidence.format(responseFormat), askForStream,
                confidence).execute()) {
            if (!response.isSuccessful()) {
                // An endpoint that does not know the stream field, or what the confidence needs, answers
                // 400: ask again without them.
                if ((askForStream || confidence != ConfidenceAsk.NONE) && response.code() == 400) {
                    log.debug("Endpoint {} refused the stream or confidence fields; asking again without them",
                            baseUrl);
                    return transcribeWithoutStream(endpoint, request, responseFormat, onDelta);
                }
                throw failed(response);
            }
            LlmTranscriptionResult result = streamed(response)
                    ? readStream(response, onDelta)
                    : readWhole(response, confidence.format(responseFormat), onDelta);
            log.debug("Transcribed {} bytes with {} in {} ms ({} characters{})",
                    request.audio().length, request.model(), System.currentTimeMillis() - start,
                    result.text().length(), streamed(response) ? ", streamed" : "");
            return result;
        } catch (IOException e) {
            throw new IllegalStateException("Transcription call to " + baseUrl + " failed: "
                    + e.getMessage(), e);
        }
    }

    private LlmTranscriptionResult transcribeWithoutStream(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request,
                                                        String responseFormat,
                                                        Consumer<String> onDelta) throws IOException {
        try (Response response = call(endpoint, request, responseFormat, false, ConfidenceAsk.NONE).execute()) {
            if (!response.isSuccessful()) throw failed(response);
            return readWhole(response, responseFormat, onDelta);
        }
    }

    /** One call with this adapter's own deadline on the shared client. */
    private Call call(LlmModelEndpoint endpoint, LlmTranscriptionModelRequest request, String responseFormat,
                      boolean askForStream, ConfidenceAsk confidence) {
        MultipartBody body = multipartBody(request, responseFormat, askForStream,
                confidence == ConfidenceAsk.LOGPROBS);
        Request.Builder http = new Request.Builder()
                .url(endpoint.baseUrl() + "/v1/audio/transcriptions")
                .post(body);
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
    MultipartBody multipartBody(LlmTranscriptionModelRequest request, String responseFormat, boolean askForStream,
                                boolean askForLogprobs) {
        MultipartBody.Builder builder = new MultipartBody.Builder().setType(MultipartBody.FORM);
        Map<String, String> fields = formFields(request, responseFormat);
        if (askForStream) fields.put("stream", "true");
        if (askForLogprobs) fields.put("include[]", "logprobs");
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

    private static boolean streamed(Response response) {
        String type = response.header("content-type");
        return type != null && type.toLowerCase(Locale.ROOT).startsWith("text/event-stream");
    }

    /** One document, handed to a listening caller in a single piece so its handling does not depend on the model. */
    private LlmTranscriptionResult readWhole(Response response, String responseFormat,
                                          Consumer<String> onDelta) throws IOException {
        String payload = response.body() != null ? response.body().string() : "";
        LlmTranscriptionResult result = parse(payload, responseFormat);
        return result.deliveredTo(onDelta);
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
                            usage.path("output_tokens").asInt(0), null);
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
                    usage.path("input_tokens").asInt(0), usage.path("output_tokens").asInt(0), confidence(root));
        } catch (IOException e) {
            log.warn("Could not parse the transcription response as JSON; using the raw body");
            return LlmTranscriptionResult.of(payload.trim());
        }
    }

    /**
     * How sure the model is, from what the answer carries: the segments of {@code verbose_json}, else the
     * token log probabilities; {@code null} where it carries neither.
     */
    static Double confidence(JsonNode root) {
        double sum = 0;
        int count = 0;
        for (JsonNode segment : root.path("segments")) {
            if (!segment.has("no_speech_prob") || !segment.has("avg_logprob")) continue;
            sum += (1 - segment.path("no_speech_prob").asDouble()) * Math.exp(segment.path("avg_logprob").asDouble());
            count++;
        }
        if (count > 0) return clamped(sum / count);
        for (JsonNode token : root.path("logprobs")) {
            if (!token.has("logprob")) continue;
            sum += token.path("logprob").asDouble();
            count++;
        }
        return count > 0 ? clamped(Math.exp(sum / count)) : null;
    }

    private static double clamped(double value) {
        return Math.max(0, Math.min(1, value));
    }

    /** What a model is asked for so that its answer says how sure it is. */
    enum ConfidenceAsk {
        NONE, SEGMENTS, LOGPROBS;

        static ConfidenceAsk of(String model) {
            String name = model == null ? "" : model.toLowerCase(Locale.ROOT);
            if (name.contains("whisper")) return SEGMENTS;
            return name.startsWith("gpt-4o") && name.contains("transcribe") && !name.contains("diarize")
                    ? LOGPROBS : NONE;
        }

        String format(String responseFormat) {
            return this == SEGMENTS ? "verbose_json" : responseFormat;
        }
    }
}

package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * What both AssemblyAI interfaces read alike: the base URL to call, the confidence of a transcript and
 * the reason of a failed call.
 */
final class AssemblyAiAnswer {

    private static final int MAX_REASON_CHARS = 300;

    private AssemblyAiAnswer() {
    }

    /** The endpoint's base URL without a trailing slash, {@code defaultBaseUrl} when it names none. */
    static String baseUrl(LlmModelEndpoint endpoint, String defaultBaseUrl) {
        String baseUrl = endpoint.baseUrl() == null || endpoint.baseUrl().isBlank()
                ? defaultBaseUrl : endpoint.baseUrl().strip();
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /** AssemblyAI's own confidence, from 0 (unsure) to 1 (sure), held to that range; {@code null} when it gives none. */
    static Double confidence(JsonNode transcript) {
        JsonNode confidence = transcript.path("confidence");
        return confidence.isNumber() ? Math.max(0, Math.min(1, confidence.asDouble())) : null;
    }

    /** What an error body says: its {@code error}, else a problem's {@code detail}, else the body, on one short line. */
    static String reason(ObjectMapper objectMapper, String payload) {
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
}

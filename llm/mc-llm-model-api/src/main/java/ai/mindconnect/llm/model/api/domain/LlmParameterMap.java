package ai.mindconnect.llm.model.api.domain;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The provider-specific parameters of one call, already merged: the config's
 * values with the request's laid over them. This is the channel the reasoning
 * controls travel through — Anthropic's {@code thinking} and {@code effort},
 * OpenAI's {@code reasoning_effort} — and each model reads only the keys it
 * understands, so an unknown key is ignored rather than refused.
 */
public record LlmParameterMap(Map<String, Object> values) {

    public static final LlmParameterMap EMPTY = new LlmParameterMap(Map.of());

    public LlmParameterMap {
        // A copy that keeps null values: a stored config may hold a key without a value.
        values = values == null ? Map.of() : Collections.unmodifiableMap(new HashMap<>(values));
    }

    /** The value under {@code key} as text, trimmed, or {@code null} when it is absent or blank. */
    public String text(String key) {
        Object value = values.get(key);
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }
}

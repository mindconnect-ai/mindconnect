package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.view.SecretText;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.RateLimit;
import ai.mindconnect.llm.management.domain.RetryPolicy;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

import java.util.Map;

/**
 * Reads the LLM config form: what was submitted, as the config to save. One
 * reading for a new config and a changed one — a new one has nothing stored
 * to fall back on, so every field comes from the form or its default.
 */
final class LlmConfigForm {

    /** What the form shows in place of a stored key; sent back unchanged, it means "keep the key". */
    static final String MASKED_KEY = SecretText.MASKED;

    private LlmConfigForm() {
    }

    /**
     * @param existing the config being edited; {@code null} for a new one
     * @param raw      the submitted form; a field it does not carry keeps the stored value
     */
    static LlmConfig toConfig(LlmConfig existing, Map<String, Object> raw) {
        var body = new FormBody(raw);
        boolean isNew = existing == null;
        boolean isAlias = body.bool("isAlias", !isNew && existing.isAlias());
        // Hidden fields still submit (by design) — an alias must not absorb
        // the invisible provider fields, and vice versa.
        LlmModelProvider provider = isAlias ? null : requiredProvider(body);
        LlmConfigType type = isNew || raw.containsKey("type")
                ? typeFrom(body, isNew ? LlmConfigType.CHAT : existing.type()) : existing.type();
        return new LlmConfig(
                isNew ? LlmConfigId.random() : existing.id(),
                body.str("name"),
                provider,
                isAlias ? null : body.str("model"),
                isAlias ? null : body.str("baseUrl"),
                isAlias ? null : apiKey(existing, provider, keptOnlyForItsBaseUrl(existing, provider, body)),
                body.dbl("defaultTemperature", isNew ? 0.7 : existing.defaultTemperature()),
                body.num("maxOutputTokens", isNew ? 4096 : existing.maxOutputTokens()),
                additionalParamsFrom(body, isNew ? Map.of() : existing.additionalParams(), provider, type),
                body.numOrNull("contextWindowTokens"),
                isAlias,
                isAlias ? body.str("delegatesTo") : null,
                isNew || raw.containsKey("retryEnabled") ? retryFrom(body) : existing.retry(),
                isNew || raw.containsKey("maxConcurrentRequests") ? rateLimitFrom(body) : existing.rateLimit(),
                type,
                isNew || raw.containsKey("capabilities") ? capabilitiesFrom(body) : existing.capabilities(),
                isNew || raw.containsKey("fallbackModels") ? body.strList("fallbackModels") : existing.fallbackModels(),
                null);
    }

    /**
     * The stored key when the form sent the mask. For LM Studio the form's key
     * is ignored, so a config just switched to it does not carry its old
     * provider's secret to a local server.
     */
    static String apiKey(LlmConfig existing, LlmModelProvider provider, String formKey) {
        if (existing == null) {
            return LlmConfigService.storedKey(null, provider, MASKED_KEY.equals(formKey) ? null : formKey);
        }
        if (provider == StandardLlmModelProvider.LM_STUDIO) {
            return LlmConfigService.storedKey(existing, provider, null);
        }
        return MASKED_KEY.equals(formKey) ? existing.apiKey() : formKey;
    }

    /**
     * The form's key, refused when it is the mask and the base URL changed: the stored key would
     * go with the next call to a host it was never meant for — the same rule as the model list.
     *
     * @throws IllegalArgumentException with {@link LlmConfigService#KEY_FOR_NEW_BASE_URL}
     */
    static String keptOnlyForItsBaseUrl(LlmConfig existing, LlmModelProvider provider, FormBody body) {
        String formKey = body.str("apiKey");
        if (existing != null && MASKED_KEY.equals(formKey) && existing.apiKey() != null
                && !existing.sendsTo(provider, body.str("baseUrl"))) {
            throw new IllegalArgumentException(LlmConfigService.KEY_FOR_NEW_BASE_URL);
        }
        return formKey;
    }

    /** The form's provider, which a non-alias config must have. */
    static LlmModelProvider requiredProvider(FormBody body) {
        String raw = body.str("provider");
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Provider is required — pick one before saving");
        }
        return LlmModelProvider.of(raw);
    }
    static LlmModelProvider providerFrom(FormBody body) {
        String raw = body.str("provider");
        if (raw == null || raw.isBlank()) return null;
        try {
            return LlmModelProvider.of(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
    static LlmConfigType typeFrom(FormBody body, LlmConfigType fallback) {
        String raw = body.str("type");
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return LlmConfigType.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
    /** {@code null} when the "Retry on rate limit" toggle is off, which means no retry. */
    static RetryPolicy retryFrom(FormBody body) {
        if (!body.bool("retryEnabled", false)) return null;
        return new RetryPolicy(
                true,
                body.num("retryMaxAttempts", RetryPolicy.DEFAULT_MAX_ATTEMPTS),
                body.longNum("retryBaseBackoffMillis", RetryPolicy.DEFAULT_BASE_BACKOFF_MILLIS),
                body.longNum("retryMaxBackoffMillis", RetryPolicy.DEFAULT_MAX_BACKOFF_MILLIS));
    }
    /**
     * A blank value removes the key ("(default)" means "omit it"). Specs of other
     * providers, and of other config types, are dropped so switching the provider or
     * the type leaves no stale parameters — a key two types share, like
     * {@code response_format}, is kept for the type it applies to; keys unknown to
     * any catalog pass through untouched.
     */
    static Map<String, Object> additionalParamsFrom(FormBody body, Map<String, Object> existing,
                                                    LlmModelProvider provider, LlmConfigType type) {
        Map<String, Object> params = new java.util.HashMap<>(
                existing != null ? existing : Map.of());
        java.util.Set<String> mine = provider == null ? java.util.Set.of()
                : provider.additionalParams(type).stream()
                        .map(ai.mindconnect.llm.management.domain.AdditionalParamSpec::key)
                        .collect(java.util.stream.Collectors.toSet());
        for (LlmModelProvider p : StandardLlmModelProvider.values()) {
            for (var spec : p.additionalParams()) {
                if (mine.contains(spec.key())) {
                    applyParam(body, params, spec.key());
                } else {
                    params.remove(spec.key());
                }
            }
        }
        return params;
    }
    static void applyParam(FormBody body, Map<String, Object> params, String key) {
        String v = body.str(key);
        if (v == null) return;            // field absent from form → leave untouched
        if (v.isBlank()) params.remove(key);
        else params.put(key, v);
    }
    /** Unknown values (a stale form) are dropped rather than failing the save. */
    static java.util.Set<LlmCapability> capabilitiesFrom(FormBody body) {
        java.util.Set<LlmCapability> capabilities = java.util.EnumSet.noneOf(LlmCapability.class);
        for (String raw : body.strList("capabilities")) {
            try {
                capabilities.add(LlmCapability.valueOf(raw.trim()));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return capabilities;
    }
    /** A blank or non-positive value means no throttling: {@code null}. */
    static RateLimit rateLimitFrom(FormBody body) {
        Integer max = body.numOrNull("maxConcurrentRequests");
        if (max == null || max < 1) return null;
        return RateLimit.of(max);
    }
}

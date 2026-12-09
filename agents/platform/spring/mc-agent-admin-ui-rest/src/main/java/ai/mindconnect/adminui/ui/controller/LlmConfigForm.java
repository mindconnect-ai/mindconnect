package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.view.SecretText;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.RateLimitConfig;
import ai.mindconnect.llm.management.domain.RetryConfig;
import ai.mindconnect.llm.gateway.service.LlmConfigService;

import java.util.Map;

/**
 * Reads the LLM config form: what was submitted, as the config to save. One
 * reading for a new config and a changed one — a new one has nothing stored
 * to fall back on, so every field comes from the form or its default.
 */
final class LlmConfigForm {

    /** What the form shows in place of a stored key; sent back unchanged, it means "keep the key". */
    static final String MASKED_KEY = SecretText.MASKED;
    /** Why a masked key is not kept: the stored key goes only to the stored base URL. */
    static final String KEY_FOR_NEW_BASE_URL = "Enter the key again for a new base URL.";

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
        return new LlmConfig(
                isNew ? LlmConfigId.random() : existing.id(),
                body.str("name"),
                provider,
                isAlias ? null : body.str("model"),
                isAlias ? null : body.str("baseUrl"),
                isAlias ? null : apiKey(existing, provider, keptOnlyForItsBaseUrl(existing, provider, body)),
                body.dbl("defaultTemperature", isNew ? 0.7 : existing.defaultTemperature()),
                body.num("maxOutputTokens", isNew ? 4096 : existing.maxOutputTokens()),
                additionalParamsFrom(body, isNew ? Map.of() : existing.additionalParams(), provider),
                body.numOrNull("contextWindowTokens"),
                isAlias,
                isAlias ? body.str("delegatesTo") : null,
                isNew || raw.containsKey("retryEnabled") ? retryFrom(body) : existing.retry(),
                isNew || raw.containsKey("maxConcurrentRequests") ? rateLimitFrom(body) : existing.rateLimit(),
                isNew || raw.containsKey("type")
                        ? typeFrom(body, isNew ? LlmConfigType.CHAT : existing.type()) : existing.type(),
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
     * @throws IllegalArgumentException with {@link #KEY_FOR_NEW_BASE_URL}
     */
    static String keptOnlyForItsBaseUrl(LlmConfig existing, LlmModelProvider provider, FormBody body) {
        String formKey = body.str("apiKey");
        if (existing != null && MASKED_KEY.equals(formKey) && existing.apiKey() != null
                && !sameHost(provider, body.str("baseUrl"), existing)) {
            throw new IllegalArgumentException(KEY_FOR_NEW_BASE_URL);
        }
        return formKey;
    }

    /**
     * Whether a call with {@code provider} at {@code baseUrl} goes where {@code stored}'s calls go:
     * a blank base URL is the provider's default, a trailing slash no difference.
     */
    static boolean sameHost(LlmModelProvider provider, String baseUrl, LlmConfig stored) {
        String asked = provider == null ? baseUrl : provider.baseUrlOr(baseUrl);
        String saved = stored.provider() == null ? stored.baseUrl() : stored.provider().baseUrlOr(stored.baseUrl());
        return normalized(asked).equals(normalized(saved));
    }

    private static String normalized(String baseUrl) {
        if (baseUrl == null) return "";
        String stripped = baseUrl.strip();
        return stripped.endsWith("/") ? stripped.substring(0, stripped.length() - 1) : stripped;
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
    static RetryConfig retryFrom(FormBody body) {
        if (!body.bool("retryEnabled", false)) return null;
        return new RetryConfig(
                true,
                body.num("retryMaxAttempts", RetryConfig.DEFAULT_MAX_ATTEMPTS),
                body.longNum("retryBaseBackoffMillis", RetryConfig.DEFAULT_BASE_BACKOFF_MILLIS),
                body.longNum("retryMaxBackoffMillis", RetryConfig.DEFAULT_MAX_BACKOFF_MILLIS));
    }
    /**
     * A blank value removes the key ("(default)" means "omit it"). Specs of other
     * providers are dropped so switching the provider leaves no stale parameters;
     * keys unknown to any catalog pass through untouched.
     */
    static Map<String, Object> additionalParamsFrom(FormBody body, Map<String, Object> existing,
                                                            LlmModelProvider provider) {
        Map<String, Object> params = new java.util.HashMap<>(
                existing != null ? existing : Map.of());
        java.util.Set<String> mine = provider == null ? java.util.Set.of()
                : provider.additionalParams().stream()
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
    static RateLimitConfig rateLimitFrom(FormBody body) {
        Integer max = body.numOrNull("maxConcurrentRequests");
        if (max == null || max < 1) return null;
        return RateLimitConfig.of(max);
    }
}

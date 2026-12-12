package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.common.SecretText;
import ai.mindconnect.agent.ui.shared.FormBody;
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
 * LLM config screens: reads the submitted config form as the config to save, keeping a masked key
 * only for its own base URL.
 */
final class LlmConfigForm {

    static final String MASK_MEANING_KEEP_THE_KEY = SecretText.MASKED;

    private LlmConfigForm() {
    }

    static LlmConfig toConfig(LlmConfig existing, Map<String, Object> raw) {
        var body = new FormBody(raw);
        boolean isNew = existing == null;
        boolean isAlias = body.bool("isAlias", !isNew && existing.isAlias());
        LlmModelProvider provider = isAlias ? null : requiredProvider(body);
        return new LlmConfig(
                isNew ? LlmConfigId.random() : existing.id(),
                body.str("name"),
                provider,
                isAlias ? null : body.str("model"),
                isAlias ? null : body.str("baseUrl"),
                isAlias ? null : storedKeyWhenMaskSent(existing, provider, keptOnlyForItsBaseUrl(existing, provider, body)),
                body.dbl("defaultTemperature", isNew ? 0.7 : existing.defaultTemperature()),
                body.num("maxOutputTokens", isNew ? 4096 : existing.maxOutputTokens()),
                additionalParamsFrom(body, isNew ? Map.of() : existing.additionalParams(), provider),
                body.numOrNull("contextWindowTokens"),
                isAlias,
                isAlias ? body.str("delegatesTo") : null,
                isNew || raw.containsKey("retryEnabled") ? retryPolicyOrNullWhenOff(body) : existing.retry(),
                isNew || raw.containsKey("maxConcurrentRequests") ? rateLimitOrNullForNoThrottling(body) : existing.rateLimit(),
                isNew || raw.containsKey("type")
                        ? typeFrom(body, isNew ? LlmConfigType.CHAT : existing.type()) : existing.type(),
                isNew || raw.containsKey("capabilities") ? capabilitiesFrom(body) : existing.capabilities(),
                isNew || raw.containsKey("fallbackModels") ? body.strList("fallbackModels") : existing.fallbackModels(),
                null);
    }

    static String storedKeyWhenMaskSent(LlmConfig existing, LlmModelProvider provider, String formKey) {
        if (existing == null) {
            return LlmConfigService.storedKey(null, provider, MASK_MEANING_KEEP_THE_KEY.equals(formKey) ? null : formKey);
        }
        if (provider == StandardLlmModelProvider.LM_STUDIO) {
            return LlmConfigService.storedKey(existing, provider, null);
        }
        return MASK_MEANING_KEEP_THE_KEY.equals(formKey) ? existing.apiKey() : formKey;
    }

    static String keptOnlyForItsBaseUrl(LlmConfig existing, LlmModelProvider provider, FormBody body) {
        String formKey = body.str("apiKey");
        if (existing != null && MASK_MEANING_KEEP_THE_KEY.equals(formKey) && existing.apiKey() != null
                && !existing.sendsTo(provider, body.str("baseUrl"))) {
            throw new IllegalArgumentException(LlmConfigService.KEY_FOR_NEW_BASE_URL);
        }
        return formKey;
    }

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
    static RetryPolicy retryPolicyOrNullWhenOff(FormBody body) {
        if (!body.bool("retryEnabled", false)) return null;
        return new RetryPolicy(
                true,
                body.num("retryMaxAttempts", RetryPolicy.DEFAULT_MAX_ATTEMPTS),
                body.longNum("retryBaseBackoffMillis", RetryPolicy.DEFAULT_BASE_BACKOFF_MILLIS),
                body.longNum("retryMaxBackoffMillis", RetryPolicy.DEFAULT_MAX_BACKOFF_MILLIS));
    }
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
        if (v == null) return;
        if (v.isBlank()) params.remove(key);
        else params.put(key, v);
    }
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
    static RateLimit rateLimitOrNullForNoThrottling(FormBody body) {
        Integer max = body.numOrNull("maxConcurrentRequests");
        if (max == null || max < 1) return null;
        return RateLimit.of(max);
    }
}

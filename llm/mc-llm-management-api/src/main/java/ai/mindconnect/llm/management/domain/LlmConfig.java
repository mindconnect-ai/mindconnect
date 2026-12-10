package ai.mindconnect.llm.management.domain;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * How a model is reached and what it may do. Written with {@link #of} and the
 * {@code with…} methods; {@link #alias} writes an alias. Free of any JSON
 * library: its stored form, lenient on unknown fields so that a config written
 * by a newer or an older version still loads, is {@code mc-llm-jackson}'s.
 */
public record LlmConfig(
        LlmConfigId id,
        String name,
        LlmModelProvider provider,
        String model,
        String baseUrl,
        String apiKey,
        double defaultTemperature,
        int maxOutputTokens,
        Map<String, Object> additionalParams,
        /** Maximum context window in tokens. Null means unknown. */
        Integer contextWindowTokens,
        /**
         * An alias carries no provider settings of its own and points at another config
         * by name via {@link #delegatesTo}, so its target can be swapped without touching callers.
         */
        boolean isAlias,
        /** Only meaningful when {@link #isAlias} is true. */
        String delegatesTo,
        /** Retry of transient provider errors (429/529); {@code null} means no retry, the call fails fast. */
        RetryPolicy retry,
        /** Concurrency limit for in-flight requests of this config; {@code null} means no limit. */
        RateLimit rateLimit,
        /**
         * {@link LlmConfigType#CHAT} by default. Only chat models have sampling settings,
         * and each type is reached through its own port.
         */
        LlmConfigType type,
        /**
         * What the model can take in and do. {@code null} means not declared, and
         * {@link LlmModelProvider#defaultCapabilities()} applies; a declared set, the
         * empty set included, always wins over that default.
         */
        Set<LlmCapability> capabilities,
        /**
         * Other configs, by name, to try in order when the provider still answers
         * HTTP 429 or 529 after {@link #retry}; a second vendor is not affected by the
         * first one's limit. Lists are not chained, and a fallback is taken only while
         * nothing has streamed yet, since switching models mid-answer would duplicate a partial reply.
         */
        List<String> fallbackModels,
        /**
         * The stored version this config was read with, for optimistic locking of edits
         * made as a whole; {@code null} saves without that check.
         */
        Long version
) {
    /** The temperature of a chat model where nobody says otherwise. */
    private static final double CHAT_TEMPERATURE = 0.7;

    /**
     * A chat config of {@code model} served by {@code provider}, called {@code name}; what is not
     * given comes from the provider's description: base URL, key, output-token cap and context
     * window ({@link LlmModelProvider#defaultBaseUrl()}, {@link LlmModelProvider#defaultApiKey()},
     * {@link LlmModelProvider#defaultMaxOutputTokens()}, {@link LlmModelProvider#defaultContextWindowTokens()});
     * the temperature is 0.7. A random id. Nothing is read from the environment: a key is what
     * {@link #withApiKey} is given, a {@code ${…}} placeholder included. A provider without a default
     * base URL, as Azure, needs {@link #withBaseUrl}.
     *
     * @param name  the name callers route by
     * @param model the model id as the provider knows it; for Azure the deployment name
     * @throws IllegalArgumentException naming every one of the three that is missing
     */
    public static LlmConfig of(String name, LlmModelProvider provider, String model) {
        List<String> missing = new ArrayList<>();
        if (name == null || name.isBlank()) missing.add("name");
        if (provider == null) missing.add("provider");
        if (model == null || model.isBlank()) missing.add("model");
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("LlmConfig is missing: " + String.join(", ", missing));
        }
        return new LlmConfig(LlmConfigId.random(), name, provider, model, provider.defaultBaseUrl(),
                provider.defaultApiKey(), CHAT_TEMPERATURE, provider.defaultMaxOutputTokens(), Map.of(),
                provider.defaultContextWindowTokens(), false, null, null, null, LlmConfigType.CHAT, null, List.of(),
                null);
    }

    /** This config under {@code id} — nothing else changes; a config made by {@link #of} has a random one. */
    public LlmConfig withId(LlmConfigId id) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo,
                retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    /** This config as read with, or to be saved against, {@code version} — nothing else changes. */
    public LlmConfig withVersion(Long version) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo,
                retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    /**
     * Normalises what a stored or hand-written config may leave out: the type
     * ({@code null} reads as CHAT), the parameter map, the fallback list. A
     * declared capability set is kept as an unmodifiable copy in declaration
     * order, so JSON and UI show a stable sequence; {@code null} stays
     * {@code null}, since not declared is a state of its own.
     */
    public LlmConfig {
        if (type == null) type = LlmConfigType.CHAT;
        if (additionalParams == null) additionalParams = Map.of();
        if (capabilities != null) {
            capabilities = capabilities.isEmpty() ? Set.of()
                    : Collections.unmodifiableSet(EnumSet.copyOf(capabilities));
        }
        fallbackModels = normaliseFallbacks(fallbackModels);
    }

    /**
     * Fallback names as stored: never null, never blank, trimmed, without
     * duplicates and in the declared order — a form or a hand-written JSON
     * file can carry all of those.
     */
    private static List<String> normaliseFallbacks(List<String> names) {
        if (names == null || names.isEmpty()) return List.of();
        LinkedHashSet<String> cleaned = new LinkedHashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) continue;
            cleaned.add(name.trim());
        }
        return List.copyOf(cleaned);
    }

    /** Has this config declared its capabilities itself, rather than leaving them to the provider? */
    public boolean declaresCapabilities() {
        return capabilities != null;
    }

    /**
     * The capabilities that hold for this config: the declared set when there
     * is one, else the provider's default, else (no provider — an alias)
     * nothing. What the runtime asks through {@link #supports}.
     */
    public Set<LlmCapability> effectiveCapabilities() {
        if (capabilities != null) return capabilities;
        return provider != null ? provider.defaultCapabilities() : Set.of();
    }

    /** Does this config — declared or by its provider's default — have the given capability? */
    public boolean supports(LlmCapability capability) {
        return effectiveCapabilities().contains(capability);
    }

    public boolean isEmbedding() {
        return type == LlmConfigType.EMBEDDING;
    }

    public boolean isSpeechToText() {
        return type == LlmConfigType.SPEECH_TO_TEXT;
    }

    /**
     * What a config shows of its key where it leaves the server: that one is set, never the key. A
     * config saved with this key keeps the one it is stored with, as long as it goes where the stored
     * one went ({@link #sendsTo}).
     */
    public static final String MASKED_API_KEY = "***";

    /** The order every store lists its configs in: by name, then by id. */
    public static final Comparator<LlmConfig> BY_NAME =
            Comparator.comparing(LlmConfig::name).thenComparing(config -> config.id().value());

    /**
     * Whether a call with {@code provider} at {@code baseUrl} goes where this config's calls go — where its
     * key may be sent: a blank base URL is the provider's default, a trailing slash no difference.
     */
    public boolean sendsTo(LlmModelProvider provider, String baseUrl) {
        return endpoint(provider, baseUrl).equals(endpoint(this.provider, this.baseUrl));
    }

    private static String endpoint(LlmModelProvider provider, String baseUrl) {
        String url = provider == null ? baseUrl : provider.baseUrlOr(baseUrl);
        if (url == null) return "";
        String stripped = url.strip();
        return stripped.endsWith("/") ? stripped.substring(0, stripped.length() - 1) : stripped;
    }

    /** This config as it is shown outside: its key, where it has one, as {@link #MASKED_API_KEY}. */
    public LlmConfig withMaskedApiKey() {
        return apiKey == null || apiKey.isBlank() ? this : withApiKey(MASKED_API_KEY);
    }

    /** As a record prints itself, except the API key: it never travels into a log or an exception message. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("LlmConfig[");
        for (RecordComponent component : LlmConfig.class.getRecordComponents()) {
            Object value;
            try {
                value = component.getAccessor().invoke(this);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            if (component.getName().equals("apiKey") && value != null) {
                value = "(set)";
            }
            text.append(text.length() > "LlmConfig[".length() ? ", " : "").append(component.getName()).append('=').append(value);
        }
        return text.append(']').toString();
    }

    /**
     * How a picker names this config: "name (provider / model)" — except an alias, which carries
     * no provider settings of its own and reads as what it points at, "name → target". A part that
     * is not set is left out, so a picker never reads "(null / null)".
     */
    public String label() {
        if (isAlias) {
            return delegatesTo == null || delegatesTo.isBlank() ? name : name + " → " + delegatesTo;
        }
        List<String> detail = new ArrayList<>();
        if (provider != null) {
            detail.add(provider.id());
        }
        if (model != null && !model.isBlank()) {
            detail.add(model);
        }
        return detail.isEmpty() ? name : name + " (" + String.join(" / ", detail) + ")";
    }

    /** The routing layer follows {@link #delegatesTo} to the target config at call time. */
    public static LlmConfig alias(String name, String delegatesTo) {
        return new LlmConfig(LlmConfigId.random(), name, null, null, null, null,
                0.0, 0, Map.of(), null, true, delegatesTo, null, null, null, null, List.of(), null);
    }

    /** Guards against runaway / circular alias chains. */
    private static final int MAX_ALIAS_DEPTH = 16;

    /**
     * Follows {@link #delegatesTo} until a concrete (non-alias) config is reached,
     * so callers can use a stable alias name (e.g. "default") whose target is swapped
     * centrally. Returns {@code this} when not an alias. Detects cycles and bounds the
     * chain length.
     *
     * @param lookup resolves a config name to a config; must return {@code null} when
     *               the name is unknown (the caller decides how to surface that)
     * @throws IllegalStateException on a missing target, a cycle, or an over-long chain
     */
    public LlmConfig resolveAlias(Function<String, LlmConfig> lookup) {
        LlmConfig config = this;
        Set<String> visited = new LinkedHashSet<>();
        while (config.isAlias()) {
            String target = config.delegatesTo();
            if (target == null || target.isBlank()) {
                throw new IllegalStateException("LLM alias '" + config.name() + "' has no delegatesTo target");
            }
            if (!visited.add(config.name())) {
                throw new IllegalStateException(
                        "Circular LLM alias chain: " + String.join(" → ", visited) + " → " + target);
            }
            if (visited.size() > MAX_ALIAS_DEPTH) {
                throw new IllegalStateException(
                        "LLM alias chain too deep (>" + MAX_ALIAS_DEPTH + "): " + String.join(" → ", visited));
            }
            LlmConfig next = lookup.apply(target);
            if (next == null) {
                throw new IllegalStateException(
                        "LLM alias '" + config.name() + "' delegates to unknown config '" + target + "'");
            }
            config = next;
        }
        return config;
    }

    /** This config under another name, the rest kept. */
    public LlmConfig withName(String name) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** This config of another model of the same provider, the rest kept. */
    public LlmConfig withModel(String model) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** Where the provider's API lives, without the {@code /v1/…} path. */
    public LlmConfig withBaseUrl(String baseUrl) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** The key, or a {@code ${NAME}} placeholder the secret resolution replaces when the config is used. */
    public LlmConfig withApiKey(String apiKey) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** The temperature a call uses unless it says otherwise. */
    public LlmConfig withDefaultTemperature(double defaultTemperature) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** The cap on the tokens of one answer; 0 is none. */
    public LlmConfig withMaxOutputTokens(int maxOutputTokens) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** The model's context window in tokens; {@code null} declares it unknown. */
    public LlmConfig withContextWindowTokens(Integer contextWindowTokens) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** Provider-specific settings in place of the ones before, see {@link LlmModelProvider#additionalParams()}. */
    public LlmConfig withAdditionalParams(Map<String, Object> additionalParams) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** Returns a copy with the given retry policy ({@code null}: no retry — the call fails fast). */
    public LlmConfig withRetry(RetryPolicy retry) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** Returns a copy with the given concurrency limit ({@code null}: no limit). */
    public LlmConfig withRateLimit(RateLimit rateLimit) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /**
     * This config of another type. A model of a type other than chat has no sampling settings, so
     * moving between chat and another type also sets the new type's temperature, output-token cap and
     * context window: 0, none and unknown for another type, 0.7 and the provider's defaults for chat.
     * Set those after the type.
     */
    public LlmConfig withType(LlmConfigType type) {
        LlmConfigType target = type != null ? type : LlmConfigType.CHAT;
        boolean chat = target == LlmConfigType.CHAT;
        if (chat == (this.type == LlmConfigType.CHAT)) {
            return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                    additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, target, capabilities,
                    fallbackModels, version);
        }
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                chat ? CHAT_TEMPERATURE : 0.0,
                chat && provider != null ? provider.defaultMaxOutputTokens() : 0, additionalParams,
                chat && provider != null ? provider.defaultContextWindowTokens() : null, isAlias, delegatesTo,
                retry, rateLimit, target, capabilities, fallbackModels, version);
    }

    /** Returns a copy declaring exactly the given capabilities ({@code null}: not declared, the provider's default applies). */
    public LlmConfig withCapabilities(Set<LlmCapability> capabilities) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /** Returns a copy whose rate-limit fallbacks are exactly the given config names ({@code null}/empty: none). */
    public LlmConfig withFallbackModels(List<String> fallbackModels) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities,
                fallbackModels, version);
    }

    /**
     * This config as an alias of the config named {@code delegatesTo}, which carries no provider settings
     * of its own; {@code null} makes it a config of its own again. Sets {@link #isAlias} and
     * {@link #delegatesTo} together.
     */
    public LlmConfig withDelegatesTo(String delegatesTo) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey, defaultTemperature, maxOutputTokens,
                additionalParams, contextWindowTokens, delegatesTo != null, delegatesTo, retry, rateLimit, type,
                capabilities, fallbackModels, version);
    }

    /** Does this config name at least one other config to fall back to on a rate limit? */
    public boolean hasFallbackModels() {
        return fallbackModels != null && !fallbackModels.isEmpty();
    }
}

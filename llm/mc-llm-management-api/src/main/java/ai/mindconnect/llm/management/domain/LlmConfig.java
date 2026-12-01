package ai.mindconnect.llm.management.domain;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * How a model is reached and what it may do. Free of any JSON library: its
 * stored form, lenient on unknown fields so that a config written by a newer
 * or an older version still loads, is {@code mc-llm-jackson}'s.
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
         * When {@code true} this config carries no provider settings of its own and
         * simply points at another config by name via {@link #delegatesTo}. Useful as
         * a stable indirection (e.g. a "default" alias) whose target can be swapped
         * without touching every caller.
         */
        boolean isAlias,
        /** Name of the config this alias delegates to. Only meaningful when {@link #isAlias} is true. */
        String delegatesTo,
        /**
         * Per-config policy for retrying transient provider errors (429/529).
         * {@code null} (the default when a config omits it) means <em>no
         * retry</em> — the call fails fast on the first transient error. Retry
         * happens only when a config explicitly supplies an enabled policy.
         */
        RetryConfig retry,
        /**
         * Per-config concurrency limit for in-flight LLM requests. {@code null}
         * (the default) means <em>no limit</em>. Enforced by
         * the chat gateway. Use it to stay
         * under a provider's rate limit when {@code run_agents} fans out many
         * parallel calls.
         */
        RateLimitConfig rateLimit,
        /**
         * What the model does — {@link LlmConfigType#CHAT} (default),
         * {@link LlmConfigType#EMBEDDING} or
         * {@link LlmConfigType#SPEECH_TO_TEXT}. Only chat models have sampling
         * settings; temperature, output tokens, thinking etc. don't apply to
         * the others, and each type is reached through its own port.
         */
        LlmConfigType type,
        /**
         * What the model can take in and do — see {@link LlmCapability}. The
         * runtime reads it: {@code VISION} and {@code DOCUMENTS} decide whether
         * an image or PDF sent with a message reaches the model as content or
         * as a placeholder line. {@code null} means <em>not declared</em> — a
         * config written before the field existed, or one that leaves the
         * decision to the provider — and then {@link LlmModelProvider#defaultCapabilities()}
         * applies; see {@link #effectiveCapabilities()}. A declared set, the
         * empty set included, always wins over that default.
         */
        Set<LlmCapability> capabilities,
        /**
         * Other configs, by name, to try in order when the provider still answers
         * HTTP 429 or 529 after this config's own {@link #retry} policy; empty means
         * the transient error propagates. A fallback may be an alias or another
         * provider entirely, which is the point: a second vendor is not affected by
         * the first one's limit. Lists are not chained, only the config the request
         * routed to is consulted, and a fallback is taken only while nothing has
         * streamed yet, since switching models mid-answer would duplicate a partial reply.
         */
        List<String> fallbackModels,
        /**
         * The stored version this config was read with — optimistic locking for
         * edits made as a whole (the admin form, a REST save). A store saves it only
         * if it is still the stored version and stores it one higher; {@code null}
         * saves without that check. See {@code ai.mindconnect.common.Versions}.
         */
        Long version
) {
    /** This config under {@code id} — nothing else changes; a config made by {@link #builder} has a random one. */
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

    /** Convenience: is this an embedding model? */
    public boolean isEmbedding() {
        return type == LlmConfigType.EMBEDDING;
    }

    /** Convenience: is this a speech-to-text model? */
    public boolean isSpeechToText() {
        return type == LlmConfigType.SPEECH_TO_TEXT;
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

    /**
     * Creates an alias config that delegates to another config by name. Aliases
     * carry no provider settings of their own — the routing layer follows
     * {@link #delegatesTo} to the target config at call time.
     */
    public static LlmConfig alias(String name, String delegatesTo) {
        return new LlmConfig(LlmConfigId.random(), name, null, null, null, null,
                0.0, 0, Map.of(), null, true, delegatesTo, null, null, null, null, List.of(), null);
    }

    /**
     * The one way to write a config by hand: say what is set, the provider fills in the rest. Provider
     * and model are required; everything else has a default, see {@link Builder}.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Collects what a config sets and leaves the rest to its provider's description. Defaults for what is
     * not set: the name is the model; base URL, key, output-token cap and context window are the
     * provider's ({@link LlmModelProvider#defaultBaseUrl()}, {@link LlmModelProvider#defaultApiKey()},
     * {@link LlmModelProvider#defaultMaxOutputTokens()}, {@link LlmModelProvider#defaultContextWindowTokens()});
     * the temperature is 0.7; the type is CHAT. A model of another type has no sampling settings, so it
     * gets temperature 0, no output-token cap and no context window. Nothing is read from the
     * environment: a key is what {@link #apiKey} is given, a {@code ${…}} placeholder included.
     */
    public static final class Builder {
        private static final double CHAT_TEMPERATURE = 0.7;

        private String name;
        private LlmModelProvider provider;
        private String model;
        private String baseUrl;
        private String apiKey;
        private Double defaultTemperature;
        private Integer maxOutputTokens;
        private Integer contextWindowTokens;
        private boolean contextWindowTokensSet;
        private Map<String, Object> additionalParams = Map.of();
        private RetryConfig retry;
        private RateLimitConfig rateLimit;
        private LlmConfigType type = LlmConfigType.CHAT;
        private Set<LlmCapability> capabilities;
        private List<String> fallbackModels = List.of();

        private Builder() {
        }

        /** The name callers route by; the model when not set. */
        public Builder name(String name) {
            this.name = name;
            return this;
        }

        /** Who serves the model. Required. */
        public Builder provider(LlmModelProvider provider) {
            this.provider = provider;
            return this;
        }

        /** The model id as the provider knows it; for Azure the deployment name. Required. */
        public Builder model(String model) {
            this.model = model;
            return this;
        }

        /** Where the provider's API lives, without the {@code /v1/…} path; the provider's default when not set. */
        public Builder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        /** The key, or a {@code ${NAME}} placeholder the secret resolution replaces when the config is used. */
        public Builder apiKey(String apiKey) {
            this.apiKey = apiKey;
            return this;
        }

        public Builder defaultTemperature(double defaultTemperature) {
            this.defaultTemperature = defaultTemperature;
            return this;
        }

        public Builder maxOutputTokens(int maxOutputTokens) {
            this.maxOutputTokens = maxOutputTokens;
            return this;
        }

        /** The model's context window in tokens; {@code null} declares it unknown. */
        public Builder contextWindowTokens(Integer contextWindowTokens) {
            this.contextWindowTokens = contextWindowTokens;
            this.contextWindowTokensSet = true;
            return this;
        }

        /** Provider-specific settings, see {@link LlmModelProvider#additionalParams()}. */
        public Builder additionalParams(Map<String, Object> additionalParams) {
            this.additionalParams = additionalParams;
            return this;
        }

        /** {@code null}, the default: no retry. */
        public Builder retry(RetryConfig retry) {
            this.retry = retry;
            return this;
        }

        /** {@code null}, the default: no limit. */
        public Builder rateLimit(RateLimitConfig rateLimit) {
            this.rateLimit = rateLimit;
            return this;
        }

        /** CHAT when not set. */
        public Builder type(LlmConfigType type) {
            this.type = type;
            return this;
        }

        /** What the model can do; not set, the provider's default capabilities apply. */
        public Builder capabilities(Set<LlmCapability> capabilities) {
            this.capabilities = capabilities;
            return this;
        }

        /** Config names to try in order when the provider still answers 429 or 529. */
        public Builder fallbackModels(List<String> fallbackModels) {
            this.fallbackModels = fallbackModels;
            return this;
        }

        /** @throws IllegalStateException naming what is missing */
        public LlmConfig build() {
            List<String> missing = new ArrayList<>();
            if (provider == null) missing.add("provider");
            if (model == null || model.isBlank()) missing.add("model");
            if (provider != null && baseUrl == null && provider.defaultBaseUrl() == null) {
                missing.add("baseUrl (" + provider.id() + " has no default)");
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("LlmConfig.builder() is missing: " + String.join(", ", missing));
            }
            LlmConfigType effectiveType = type != null ? type : LlmConfigType.CHAT;
            boolean chat = effectiveType == LlmConfigType.CHAT;
            return new LlmConfig(LlmConfigId.random(),
                    name != null ? name : model,
                    provider,
                    model,
                    baseUrl != null ? baseUrl : provider.defaultBaseUrl(),
                    apiKey != null ? apiKey : provider.defaultApiKey(),
                    defaultTemperature != null ? defaultTemperature : chat ? CHAT_TEMPERATURE : 0.0,
                    maxOutputTokens != null ? maxOutputTokens : chat ? provider.defaultMaxOutputTokens() : 0,
                    additionalParams,
                    contextWindowTokensSet ? contextWindowTokens : chat ? provider.defaultContextWindowTokens() : null,
                    false, null, retry, rateLimit, effectiveType, capabilities, fallbackModels, null);
        }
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

    public LlmConfig withContextWindowTokens(Integer contextWindowTokens) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    public LlmConfig withApiKey(String apiKey) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    /** Returns a copy with the given retry policy ({@code null}: no retry — the call fails fast). */
    public LlmConfig withRetry(RetryConfig retry) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    /** Returns a copy whose rate-limit fallbacks are exactly the given config names ({@code null}/empty: none). */
    public LlmConfig withFallbackModels(List<String> fallbackModels) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities, fallbackModels, version);
    }

    /** Does this config name at least one other config to fall back to on a rate limit? */
    public boolean hasFallbackModels() {
        return fallbackModels != null && !fallbackModels.isEmpty();
    }

    /** Returns a copy declaring exactly the given capabilities ({@code null}: not declared, the provider's default applies). */
    public LlmConfig withCapabilities(Set<LlmCapability> capabilities) {
        return new LlmConfig(id, name, provider, model, baseUrl, apiKey,
                defaultTemperature, maxOutputTokens, additionalParams, contextWindowTokens, isAlias, delegatesTo, retry, rateLimit, type, capabilities, fallbackModels, version);
    }
}

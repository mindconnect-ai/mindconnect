package ai.mindconnect.agent.starter.session;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.Environment;

import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.RateLimit;
import ai.mindconnect.llm.management.domain.RetryPolicy;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The LLM configs an application states in its properties, one under
 * {@code mindconnect.llm.configs.<name>} each, and the default config a new agent is given.
 *
 * <p>The properties are read as written: a {@code ${NAME}} in a text field stays in the config and is
 * resolved by the gateway at each call, as in a stored config — so the key itself never sits in a config
 * a screen or the REST API shows, and a user's own key still takes its place. A config's id follows from
 * its name, so a link to it holds from one start to the next.
 */
final class LlmConfigPropertyReader {

    static final String PREFIX = "mindconnect.llm.configs";
    static final String DEFAULT_CONFIG = "mindconnect.llm.default-config";

    private LlmConfigPropertyReader() {
    }

    /**
     * One entry under {@link #PREFIX}, as Spring binds it; what is not set is {@code null}.
     *
     * @param delegatesTo when set, the entry is an alias of the config of that name and sets nothing else
     */
    record Entry(String provider, String model, String baseUrl, String apiKey, Double defaultTemperature,
                 Integer maxOutputTokens, Integer contextWindowTokens, LlmConfigType type,
                 Set<LlmCapability> capabilities, Map<String, String> additionalParams, List<String> fallbackModels,
                 Retry retry, RateLimitEntry rateLimit, String delegatesTo) {

        /** The API key never travels into a log or an exception message. */
        @Override
        public String toString() {
            return "Entry[provider=" + provider + ", model=" + model + ", baseUrl=" + baseUrl
                    + (delegatesTo != null ? ", alias of " + delegatesTo : "") + "]";
        }
    }

    /** {@code retry.*}: what is not set has the stored form's default. */
    record Retry(Boolean enabled, Integer maxAttempts, Long baseBackoffMillis, Long maxBackoffMillis) {
    }

    /** {@code rate-limit.*}. */
    record RateLimitEntry(Integer maxConcurrentRequests) {
    }

    /**
     * The configs under {@link #PREFIX}, in the order the properties name them; none when nothing is set.
     *
     * @param ownProvider the providers of the application's own besides ours, which a config may name too
     * @throws IllegalStateException naming the property of an unknown provider or a missing field
     */
    static List<LlmConfig> read(Environment environment, LlmModelProvider... ownProvider) {
        Map<String, Entry> entries = entries(environment);
        List<LlmConfig> configs = new ArrayList<>();
        List<LlmModelProvider> providers = new ArrayList<>(Arrays.asList(StandardLlmModelProvider.values()));
        providers.addAll(Arrays.asList(ownProvider));
        entries.forEach((name, entry) -> configs.add(config(name, entry, providers)));
        return configs;
    }

    /**
     * The default config, the one a new agent is given when none is chosen: the one {@link #DEFAULT_CONFIG} names,
     * stored or stated; unset, the one config of {@code configs} when there is exactly one; else none.
     */
    static Optional<String> defaultConfig(Environment environment, List<String> configs) {
        String named = environment.getProperty(DEFAULT_CONFIG);
        if (named != null && !named.isBlank()) {
            return Optional.of(named.strip());
        }
        return configs.size() == 1 ? Optional.of(configs.get(0)) : Optional.empty();
    }

    /** The names of the configs under {@link #PREFIX}, in the order the properties name them; read without a provider. */
    static List<String> names(Environment environment) {
        return List.copyOf(entries(environment).keySet());
    }

    private static Map<String, Entry> entries(Environment environment) {
        // Without a placeholder resolver: what is written is what the config holds, see the class comment.
        return new Binder(ConfigurationPropertySources.get(environment))
                .bind(PREFIX, Bindable.mapOf(String.class, Entry.class))
                .orElse(Map.of());
    }

    private static LlmConfig config(String name, Entry entry, List<LlmModelProvider> providers) {
        String key = PREFIX + "." + name;
        LlmConfigId id = LlmConfigId.of(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString());
        if (entry.delegatesTo() != null) {
            // An alias names its target and nothing else; anything more would silently be ignored.
            if (!entry.equals(aliasOnly(entry.delegatesTo()))) {
                throw new IllegalStateException(key + ".delegates-to makes an alias, which sets nothing else");
            }
            return LlmConfig.alias(name, entry.delegatesTo()).withId(id);
        }
        LlmModelProvider provider = provider(key, entry.provider(), providers);
        if (entry.model() == null || entry.model().isBlank()) {
            throw new IllegalStateException(key + ".model is missing");
        }
        if (entry.baseUrl() == null && provider.defaultBaseUrl() == null
                && provider != StandardLlmModelProvider.ASSEMBLYAI) {
            throw new IllegalStateException(key + ".base-url is missing: " + provider.id() + " has no default");
        }
        // The type first: it sets the sampling defaults of its kind, which the entry may then override.
        LlmConfig config = LlmConfig.of(name, provider, entry.model()).withId(id)
                .withType(entry.type())
                .withCapabilities(entry.capabilities())
                .withFallbackModels(entry.fallbackModels());
        if (entry.baseUrl() != null) config = config.withBaseUrl(entry.baseUrl());
        if (entry.apiKey() != null) config = config.withApiKey(entry.apiKey());
        if (entry.defaultTemperature() != null) config = config.withDefaultTemperature(entry.defaultTemperature());
        if (entry.maxOutputTokens() != null) config = config.withMaxOutputTokens(entry.maxOutputTokens());
        if (entry.contextWindowTokens() != null) config = config.withContextWindowTokens(entry.contextWindowTokens());
        if (entry.additionalParams() != null) config = config.withAdditionalParams(Map.copyOf(entry.additionalParams()));
        if (entry.retry() != null) {
            Retry retry = entry.retry();
            config = config.withRetry(RetryPolicy.fromJson(retry.enabled(), retry.maxAttempts(),
                    retry.baseBackoffMillis(), retry.maxBackoffMillis()));
        }
        if (entry.rateLimit() != null) {
            Integer limit = entry.rateLimit().maxConcurrentRequests();
            config = config.withRateLimit(RateLimit.of(
                    limit != null ? limit : RateLimit.DEFAULT_MAX_CONCURRENT_REQUESTS));
        }
        return config;
    }

    private static Entry aliasOnly(String delegatesTo) {
        return new Entry(null, null, null, null, null, null, null, null, null, null, null, null, null, delegatesTo);
    }

    /** A provider by its id in any case, a dash for an underscore: {@code openai}, {@code azure-openai}. */
    private static LlmModelProvider provider(String key, String value, List<LlmModelProvider> providers) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(key + ".provider is missing");
        }
        String id = value.strip().toUpperCase(Locale.ROOT).replace('-', '_');
        return providers.stream()
                .filter(provider -> provider.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(key + ".provider '" + value + "' is no provider; one of "
                        + providers.stream()
                                .map(provider -> provider.id().toLowerCase(Locale.ROOT).replace('_', '-'))
                                .collect(Collectors.joining(", "))));
    }
}

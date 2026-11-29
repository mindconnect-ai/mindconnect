package ai.mindconnect.agent.registry.adapter.github;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/** Reads the registries from GitHub, an index kept for a while and every request given up after a while. */
public final class GitHubRegistryClientPlugin implements Plugin {

    /** How long a registry's index is kept before it is read again. */
    public static final Setting<Duration> CACHE_TTL = duration("registry.cache-ttl",
            "how long a registry's index is kept before it is read again").defaultsTo(Duration.ofMinutes(10));

    /** How long a request to GitHub may take. */
    public static final Setting<Duration> TIMEOUT = duration("registry.timeout",
            "how long a request to GitHub may take").defaultsTo(Duration.ofSeconds(20));

    @Override
    public String name() {
        return "registry-client-github";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(CACHE_TTL, TIMEOUT);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(RegistryClient.class, () -> new GitHubRegistryClient(registry.setting(CACHE_TTL),
                registry.setting(TIMEOUT), registry.get(JsonMapperFactory.class)));
    }

    /** {@code PT10M}, or as properties are often written: {@code 10m}, {@code 20s}, {@code 500ms}, {@code 1h}, {@code 1d}. */
    private static Setting<Duration> duration(String key, String description) {
        return Setting.of(key, description, text -> {
            String value = text.strip().toLowerCase(Locale.ROOT);
            try {
                if (value.startsWith("p")) {
                    return Duration.parse(value.toUpperCase(Locale.ROOT));
                }
                if (value.endsWith("ms")) {
                    return Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2)));
                }
                long amount = Long.parseLong(value.substring(0, value.length() - 1));
                return switch (value.charAt(value.length() - 1)) {
                    case 's' -> Duration.ofSeconds(amount);
                    case 'm' -> Duration.ofMinutes(amount);
                    case 'h' -> Duration.ofHours(amount);
                    case 'd' -> Duration.ofDays(amount);
                    default -> throw new IllegalArgumentException("not a duration");
                };
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("not a duration, such as PT10M or 10m");
            }
        });
    }
}

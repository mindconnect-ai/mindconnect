package ai.mindconnect.agent.registry.adapter.github;

import java.time.Duration;
import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/** Reads the registries from GitHub, an index kept for a while and every request given up after a while. */
public final class GitHubRegistryClientPlugin implements Plugin {

    /** How long a registry's index is kept before it is read again. */
    public static final Setting<Duration> CACHE_TTL = Setting.duration("registry.cache-ttl",
            "how long a registry's index is kept before it is read again").defaultsTo(Duration.ofMinutes(10));

    /** How long a request to GitHub may take. */
    public static final Setting<Duration> TIMEOUT = Setting.duration("registry.timeout",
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
}

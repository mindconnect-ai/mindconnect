package ai.mindconnect.agent.registry.adapter.github;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/** Reads the registries from GitHub, an index kept for a while and every request given up after a while. */
public final class GitHubRegistryClientPlugin implements Plugin {

    /** How long a registry's index is kept before it is read again. */
    public static final Setting<Duration> CACHE_TTL = Setting.duration("registry.cache-ttl",
            "how long a registry's index is kept before it is read again").defaultsTo(Duration.ofMinutes(10));

    /** How long a request to GitHub may take. */
    public static final Setting<Duration> TIMEOUT = Setting.duration("registry.timeout",
            "how long a request to GitHub may take").defaultsTo(Duration.ofSeconds(20));

    /** Hosts a registry may be read from, over https; github.com's raw host unless the operator lists others. */
    public static final Setting<List<String>> ALLOWED_HOSTS = Setting.of("registry.allowed-hosts",
            "comma-separated hosts a registry may be read from, over https only", RegistryAccess::list)
            .defaultsTo(List.of(RegistryAccess.GITHUB_RAW_HOST));

    /** Environment variables a registry source may name as its token; none unless the operator lists them. */
    public static final Setting<List<String>> TOKEN_ENV_VARS = Setting.of("registry.token-env-vars",
            "comma-separated environment variables a registry source may name as its token", RegistryAccess::list)
            .defaultsTo(List.of());

    @Override
    public String name() {
        return "registry-client-github";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(CACHE_TTL, TIMEOUT, ALLOWED_HOSTS, TOKEN_ENV_VARS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(RegistryClient.class, () -> new GitHubRegistryClient(registry.getSetting(CACHE_TTL),
                registry.getSetting(TIMEOUT), System::getenv,
                new RegistryAccess(new LinkedHashSet<>(registry.getSetting(ALLOWED_HOSTS)),
                        new LinkedHashSet<>(registry.getSetting(TOKEN_ENV_VARS))),
                registry.get(JsonMapperFactory.class)));
    }
}

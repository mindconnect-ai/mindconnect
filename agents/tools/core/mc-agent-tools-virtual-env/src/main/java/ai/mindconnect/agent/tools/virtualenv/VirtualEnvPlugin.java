package ai.mindconnect.agent.tools.virtualenv;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * With {@link #URL} set, the agent's file tools, {@code bash} and {@code code_execute} work on the
 * session's workspace on that virtual environment server instead of this machine: the plugin
 * provides the {@link WorkspaceProvider} the tools find in their environment. Without it the
 * plugin provides nothing and the tools stay on this machine.
 *
 * <p>A host without Spring installs the plugin and gives the settings to its builder; a Spring
 * host reads the same keys through {@code mc-agent-starter-virtual-env}. A host that signs
 * on-behalf tokens ({@link #ISSUER}) publishes {@link OnBehalfTokens#jwks()}, which this plugin
 * provides too, where the server fetches it; the starter serves it at
 * {@code /.well-known/mc-virtual-env/jwks.json}.
 */
public final class VirtualEnvPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(VirtualEnvPlugin.class);

    /** The server, e.g. {@code http://10.0.0.5:9120}; blank for none. */
    public static final Setting<String> URL = Setting.text("mindconnect.virtual-env.client.url",
            "the virtual environment server the tools work on, e.g. http://10.0.0.5:9120; blank for this machine")
            .defaultsTo("");

    /** The template of a binding without an {@code environment} override. */
    public static final Setting<String> DEFAULT_TEMPLATE = Setting.text(
            "mindconnect.virtual-env.client.default-template",
            "the template of a tool binding without an environment override").defaultsTo("python");

    /**
     * Signs a short-lived token per call for the calling user ({@link OnBehalfTokens}) under this
     * issuer name; the server trusts that issuer and tells users apart by it. Blank for none.
     */
    public static final Setting<String> ISSUER = Setting.text("mindconnect.virtual-env.client.issuer",
            "the issuer of the on-behalf tokens signed per call; blank to sign none").defaultsTo("");

    /** The {@code aud} of the on-behalf tokens. */
    public static final Setting<String> AUDIENCE = Setting.text("mindconnect.virtual-env.client.audience",
            "the audience of the on-behalf tokens").defaultsTo("mc-virtual-env");

    /** How long an on-behalf token is valid. */
    public static final Setting<Duration> TOKEN_LIFETIME = Setting.duration(
            "mindconnect.virtual-env.client.token-lifetime", "how long an on-behalf token is valid, e.g. 5m")
            .defaultsTo(Duration.ofMinutes(5));

    /** Instead of on-behalf tokens: one fixed bearer token for every call; blank for a server without authentication. */
    public static final Setting<String> TOKEN = Setting.text("mindconnect.virtual-env.client.token",
            "one fixed bearer token for every call, where no issuer is set; blank for none").defaultsTo("").asSecret();

    /** How long a command waits for a queued environment. */
    public static final Setting<Duration> QUEUE_TIMEOUT = Setting.duration(
            "mindconnect.virtual-env.client.queue-timeout", "how long a command waits for a queued environment")
            .defaultsTo(Duration.ofMinutes(10));

    /** How long a file call may take. */
    public static final Setting<Duration> REQUEST_TIMEOUT = Setting.duration(
            "mindconnect.virtual-env.client.request-timeout", "how long a file call may take")
            .defaultsTo(Duration.ofSeconds(60));

    /**
     * How long the client keeps what it knows about a workspace nobody uses; the server stops idle
     * environments by itself. Keep it below the server's retention.
     */
    public static final Setting<Duration> IDLE_TIMEOUT = Setting.duration(
            "mindconnect.virtual-env.client.idle-timeout",
            "how long the client keeps what it knows about a workspace nobody uses")
            .defaultsTo(VirtualEnvWorkspaceProvider.DEFAULT_IDLE_TIMEOUT);

    @Override
    public String name() {
        return "virtual-env";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(URL, DEFAULT_TEMPLATE, ISSUER, AUDIENCE, TOKEN_LIFETIME, TOKEN, QUEUE_TIMEOUT,
                REQUEST_TIMEOUT, IDLE_TIMEOUT);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.setting(URL).isBlank()) {
            return;
        }
        if (!registry.setting(ISSUER).isBlank()) {
            registry.provide(OnBehalfTokens.class, () -> onBehalfTokens(registry::setting).orElseThrow());
        }
        registry.provide(WorkspaceProvider.class, () -> workspaceProvider(registry::setting,
                registry.find(OnBehalfTokens.class).orElse(null), registry.find(ScopeSupplier.class).orElse(null),
                registry.get(JsonMapperFactory.class)));
    }

    /**
     * The signer of the on-behalf tokens the settings ask for; empty without an {@link #ISSUER}.
     *
     * @param settings the value of each setting, as the host reads them
     */
    public static Optional<OnBehalfTokens> onBehalfTokens(Function<Setting<?>, Object> settings) {
        String issuer = (String) settings.apply(ISSUER);
        if (issuer == null || issuer.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new OnBehalfTokens(issuer, (String) settings.apply(AUDIENCE),
                (Duration) settings.apply(TOKEN_LIFETIME)));
    }

    /**
     * The workspaces on the server of {@link #URL}, calls signed by {@code signer} where there is
     * one, else carrying the fixed {@link #TOKEN} or none.
     *
     * @param settings the value of each setting, as the host reads them
     * @param signer   the on-behalf tokens; {@code null} for none
     * @param scopeSupplier   whom a call works for, for the on-behalf tokens; {@code null} where nobody is bound
     */
    public static VirtualEnvWorkspaceProvider workspaceProvider(Function<Setting<?>, Object> settings,
                                                                OnBehalfTokens signer, ScopeSupplier scopeSupplier,
                                                                JsonMapperFactory json) {
        String url = (String) settings.apply(URL);
        String token = (String) settings.apply(TOKEN);
        String template = (String) settings.apply(DEFAULT_TEMPLATE);
        TokenSource tokens;
        String auth;
        if (signer != null) {
            if (token != null && !token.isBlank()) {
                log.warn("{} is ignored: calls carry on-behalf tokens of issuer {}", TOKEN.key(), signer.issuer());
            }
            tokens = new OnBehalfTokenSource(signer, scopeSupplier);
            auth = "on-behalf tokens of issuer " + signer.issuer();
        } else if (token != null && !token.isBlank()) {
            tokens = TokenSource.fixed(token);
            auth = "a fixed token";
        } else {
            tokens = TokenSource.none();
            auth = "no token";
        }
        VirtualEnvClient client = new VirtualEnvClient(URI.create(url), tokens,
                (Duration) settings.apply(REQUEST_TIMEOUT), json);
        log.info("Agent tools work in virtual environments on {} (default template {}, {})", url, template, auth);
        return new VirtualEnvWorkspaceProvider(client, template, (Duration) settings.apply(QUEUE_TIMEOUT),
                (Duration) settings.apply(IDLE_TIMEOUT), Clock.systemUTC());
    }
}

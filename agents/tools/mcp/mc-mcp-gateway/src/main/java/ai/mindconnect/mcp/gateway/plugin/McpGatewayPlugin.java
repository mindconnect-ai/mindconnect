package ai.mindconnect.mcp.gateway.plugin;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.mcp.gateway.adapter.encryption.EncryptingMcpServerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.List;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.gateway.adapter.memory.InMemoryMcpDiscoveryStore;
import ai.mindconnect.mcp.gateway.adapter.memory.InMemoryMcpServerRepository;
import ai.mindconnect.mcp.gateway.service.McpStartPolicy;
import ai.mindconnect.mcp.gateway.service.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.service.LocalMcpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.out.McpDiscoveryStore;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.mcp.proxy.SdkMcpProxy;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;

/**
 * The in-process MCP gateway in a plugin host: registered servers, their tools and the connections to
 * them. The tool registry's MCP provider asks its environment for the {@link McpGateway} provided here,
 * so with this plugin installed every registered server's tools are tools of the runtime.
 *
 * <p>The registrations are kept where a {@link McpStoreFactory} says — {@code FileMcpStorePlugin} for
 * files — and in memory where nobody provides one. What starts on the machine is the installation's
 * decision: process and docker targets stay off until it allows them, with or without sign-in. The
 * values of a registration's {@code env} and {@code headers} are kept encrypted when the registry has
 * a {@link SecretCipher}.
 */
public final class McpGatewayPlugin implements Plugin {

    private static final Logger log = LoggerFactory.getLogger(McpGatewayPlugin.class);

    /** Whether servers registered as a local process start on this machine. */
    public static final Setting<Boolean> ALLOW_PROCESS = Setting.flag("mcp.allow-process",
            "whether MCP servers registered as a local process start on this machine").defaultsTo(false);

    /** Whether servers registered as a container start through the container runtime of this machine. */
    public static final Setting<Boolean> ALLOW_DOCKER = Setting.flag("mcp.allow-docker",
            "whether MCP servers registered as a container start on this machine").defaultsTo(false);

    private PluginRegistry installedIn;
    private McpServerRepository repository;
    private LocalMcpGateway gateway;

    @Override
    public String name() {
        return "mcp-gateway";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ALLOW_PROCESS, ALLOW_DOCKER);
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        registry.provideDefault(McpStoreFactory.class, InMemoryStores::new);
        registry.provide(McpGateway.class, () -> gateway(registry));
        registry.provide(McpRegistryAdmin.class, () -> {
            LocalMcpGateway made = gateway(registry);
            return new LocalMcpRegistryAdmin(repository, made, () -> registry.find(AccessGuard.class),
                    () -> registry.find(AccessGrantFollower.class));
        });
    }

    /** With an encryption key, what was stored in plain or in an earlier scheme is stored encrypted. */
    private void prepare() {
        if (installedIn.find(SecretCipher.class).isEmpty()) {
            return;
        }
        gateway(installedIn);
        if (repository instanceof EncryptingMcpServerRepository encrypting) {
            int rewritten = encrypting.encryptStoredValues();
            if (rewritten > 0) {
                log.info("The env and header values of {} MCP server(s) are now stored encrypted", rewritten);
            }
        }
    }

    /** Ends the connections the gateway opened, and the servers it started. */
    private synchronized void close() {
        if (gateway != null) {
            gateway.close();
        }
    }

    /** One gateway and one set of stores for both services: the admin's changes are what the gateway reads. */
    private synchronized LocalMcpGateway gateway(PluginRegistry registry) {
        if (gateway == null) {
            ScopeSupplier scope = registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
            McpStoreFactory mcpStoreFactory = registry.get(McpStoreFactory.class);
            McpServerRepository stored = mcpStoreFactory.serverRepository(scope);
            repository = registry.find(SecretCipher.class)
                    .<McpServerRepository>map(key -> new EncryptingMcpServerRepository(stored, key))
                    .orElse(stored);
            gateway = LocalMcpGateway.withOwnSessionRegistry(repository, new SdkMcpProxy(),
                    mcpStoreFactory.discoveryStore(scope), scope, "auto",
                    new McpStartPolicy(registry.getSetting(ALLOW_PROCESS), registry.getSetting(ALLOW_DOCKER)));
        }
        return gateway;
    }

    /** Registrations and discoveries in memory, gone with the process. */
    private static final class InMemoryStores implements McpStoreFactory {
        @Override public McpServerRepository serverRepository(ScopeSupplier scope) {
            return new InMemoryMcpServerRepository(List.of());
        }
        @Override public McpDiscoveryStore discoveryStore(ScopeSupplier scope) { return new InMemoryMcpDiscoveryStore(); }
    }
}

package ai.mindconnect.mcp.gateway.local.plugin;

import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.gateway.local.adapter.memory.InMemoryMcpDiscoveryStore;
import ai.mindconnect.mcp.gateway.local.adapter.memory.InMemoryMcpServerRepository;
import ai.mindconnect.mcp.gateway.local.domain.McpStartPolicy;
import ai.mindconnect.mcp.gateway.port.out.McpDiscoveryStore;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.mcp.gateway.local.service.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.local.service.LocalMcpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.proxy.McpProxy;
import ai.mindconnect.mcp.proxy.McpSessionRegistry;
import ai.mindconnect.mcp.proxy.SdkMcpProxy;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The in-process MCP gateway in a plugin host: registered servers, their tools and the connections to
 * them. The tool registry's MCP provider asks its environment for the {@link McpGateway} provided here,
 * so with this plugin installed every registered server's tools are tools of the runtime.
 *
 * <p>The registrations are kept where a {@link McpStoreFactory} says — {@code FileMcpStorePlugin} for
 * files — and in memory where nobody provides one. Unlike a server with sign-in, a program decides
 * itself what starts on its machine: process and docker targets stay off until it allows them.
 */
public final class McpGatewayPlugin implements Plugin {

    /** Whether servers registered as a local process start on this machine. */
    public static final Setting<Boolean> ALLOW_PROCESS = Setting.flag("mcp.allow-process",
            "whether MCP servers registered as a local process start on this machine").defaultsTo(false);

    /** Whether servers registered as a container start through the container runtime of this machine. */
    public static final Setting<Boolean> ALLOW_DOCKER = Setting.flag("mcp.allow-docker",
            "whether MCP servers registered as a container start on this machine").defaultsTo(false);

    private McpServerRepository repository;
    private McpSessionRegistry mcpSessionRegistry;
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
        registry.provideDefault(McpStoreFactory.class, InMemoryStores::new);
        registry.provide(McpGateway.class, () -> gateway(registry));
        registry.provide(McpRegistryAdmin.class, () -> {
            LocalMcpGateway made = gateway(registry);
            return new LocalMcpRegistryAdmin(repository, made);
        });
    }

    /** Ends the connections the gateway opened, and the servers it started. */
    @Override
    public synchronized void close() {
        if (gateway != null) {
            gateway.close();
            mcpSessionRegistry.shutdown();
        }
    }

    /** One gateway and one set of stores for both services: the admin's changes are what the gateway reads. */
    private synchronized LocalMcpGateway gateway(PluginRegistry registry) {
        if (gateway == null) {
            ScopeSupplier scope = registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
            McpStoreFactory mcpStoreFactory = registry.get(McpStoreFactory.class);
            McpProxy proxy = new SdkMcpProxy();
            repository = mcpStoreFactory.serverRepository(scope);
            mcpSessionRegistry = new McpSessionRegistry(proxy);
            gateway = new LocalMcpGateway(repository, proxy, mcpSessionRegistry, mcpStoreFactory.discoveryStore(scope), scope, "auto",
                    new McpStartPolicy(registry.setting(ALLOW_PROCESS), registry.setting(ALLOW_DOCKER)));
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

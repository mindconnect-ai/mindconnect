package ai.mindconnect.agent.tools.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.mcp.gateway.local.adapter.memory.InMemoryMcpDiscoveryStore;
import ai.mindconnect.mcp.gateway.local.adapter.memory.InMemoryMcpServerRepository;
import ai.mindconnect.mcp.gateway.local.service.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.local.domain.McpStartPolicy;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.proxy.McpProxy;
import ai.mindconnect.mcp.proxy.McpSessionRegistry;
import ai.mindconnect.mcp.proxy.SdkMcpProxy;

/**
 * The tools of MCP servers named in code, for a bare agent loop: every tool
 * of every server, as {@code <server id>_<tool>}. It builds what a server
 * needs — the gateway, its connections, the registrations and what was
 * discovered of each server, all in memory — and the tools run on the
 * provider's own connection, so a server's connection lasts as long as this
 * resolver. Closing it ends the connections and stops the servers it started.
 *
 * <p>A server starts the first time its tools are asked for, not before.
 * Servers run as processes or are reached over HTTP; containers are not
 * started here.
 */
public final class McpToolResolver implements ToolResolver, AutoCloseable {

    private final McpMultiToolProvider provider;
    private final List<AutoCloseable> built;

    private McpToolResolver(McpMultiToolProvider provider, List<AutoCloseable> built) {
        this.provider = provider;
        this.built = built;
    }

    /** The tools of {@code servers}. */
    public static McpToolResolver of(McpServer... servers) {
        return of(List.of(servers));
    }

    /** As {@link #of(McpServer...)}, for servers gathered at run time. */
    public static McpToolResolver of(List<McpServer> servers) {
        ScopeSupplier scope = ScopeSupplier.local();
        McpProxy proxy = new SdkMcpProxy();
        McpSessionRegistry mcpSessionRegistry = new McpSessionRegistry(proxy);
        LocalMcpGateway gateway = new LocalMcpGateway(
                new InMemoryMcpServerRepository(servers.stream().map(McpServer::registration).toList()),
                proxy, mcpSessionRegistry, new InMemoryMcpDiscoveryStore(), scope, "none", new McpStartPolicy(true, false));
        return over(gateway, scope, List.of(gateway, mcpSessionRegistry));
    }

    /**
     * The tools {@code gateway} offers, on the provider's own connection;
     * closing releases that connection, then closes {@code built} in order.
     */
    static McpToolResolver over(McpGateway gateway, ScopeSupplier scope, List<AutoCloseable> built) {
        McpMultiToolProvider provider = new McpMultiToolProvider();
        provider.bind(new ToolEnvironment() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> type) {
                if (type == McpGateway.class) return Optional.of((T) gateway);
                if (type == ScopeSupplier.class) return Optional.of((T) scope);
                return Optional.empty();
            }

            @Override
            public Optional<String> getString(String key) {
                return Optional.empty();
            }
        });
        List<AutoCloseable> closing = new ArrayList<>();
        closing.add(provider);
        closing.addAll(built);
        return new McpToolResolver(provider, List.copyOf(closing));
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return provider.toolNames().stream()
                .map(this::resolve)
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        if (!provider.toolNames().contains(name)) return Optional.empty();
        return provider.create(name, ToolBinding.of(name), Optional.empty());
    }

    /** Releases the tools' connections, then closes the gateway and its connections, each even when one fails. */
    @Override
    public void close() {
        RuntimeException failure = null;
        for (AutoCloseable each : built) {
            try {
                each.close();
            } catch (Exception e) {
                if (failure == null) {
                    failure = new IllegalStateException("Closing the MCP tool resolver failed", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }
}

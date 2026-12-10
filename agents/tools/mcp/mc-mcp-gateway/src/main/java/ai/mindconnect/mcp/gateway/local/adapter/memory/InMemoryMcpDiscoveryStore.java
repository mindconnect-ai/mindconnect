package ai.mindconnect.mcp.gateway.local.adapter.memory;

import ai.mindconnect.mcp.gateway.port.out.McpDiscoveryStore;

import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpServerId;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** What was discovered of each server, held in memory: a program that keeps nothing between runs asks again. */
public final class InMemoryMcpDiscoveryStore implements McpDiscoveryStore {

    private final Map<McpServerId, McpDiscovery> byServer = new ConcurrentHashMap<>();

    @Override
    public Optional<McpDiscovery> findById(McpServerId server) {
        return Optional.ofNullable(byServer.get(server));
    }

    @Override
    public void save(McpServerId server, McpDiscovery discovery) {
        byServer.put(server, discovery);
    }

    @Override
    public boolean deleteById(McpServerId server) {
        return byServer.remove(server) != null;
    }
}

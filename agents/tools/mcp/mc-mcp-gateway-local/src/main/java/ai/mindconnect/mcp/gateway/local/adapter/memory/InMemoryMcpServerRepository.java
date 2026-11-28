package ai.mindconnect.mcp.gateway.local.adapter.memory;

import ai.mindconnect.mcp.gateway.local.port.out.McpServerRepository;

import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Registrations held in memory, for a program that names its servers in code
 * and keeps nothing between runs — an agent loop given its MCP servers.
 */
public final class InMemoryMcpServerRepository implements McpServerRepository {

    private final Map<String, McpServerRegistration> byId = new ConcurrentSkipListMap<>();
    private final AtomicLong version = new AtomicLong();

    public InMemoryMcpServerRepository(List<McpServerRegistration> registration) {
        registration.forEach(this::save);
    }

    @Override
    public Optional<McpServerRegistration> findById(McpServerId id) {
        return Optional.ofNullable(byId.get(id.value()));
    }

    @Override
    public List<McpServerRegistration> findAll() {
        return List.copyOf(byId.values());
    }

    @Override
    public Optional<McpServerRegistration> findByName(String name) {
        return byId.values().stream().filter(r -> r.displayName().equalsIgnoreCase(name)).findFirst();
    }

    @Override
    public void save(McpServerRegistration registration) {
        byId.put(registration.id().value(), registration);
        version.incrementAndGet();
    }

    @Override
    public void deleteById(McpServerId id) {
        if (byId.remove(id.value()) != null) version.incrementAndGet();
    }

    @Override
    public long version() {
        return version.get();
    }
}

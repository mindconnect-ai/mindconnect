package ai.mindconnect.mcp.export.adapter.memory;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/**
 * Exports held in memory, for a program that keeps nothing between runs. An export belongs to the
 * namespace of the call that saved it: the same name in another namespace is another export.
 */
public final class InMemoryMcpExportRepository implements McpExportRepository {

    private final ScopeSupplier scope;
    private final Map<String, Map<String, McpExportDefinition>> byNamespace = new ConcurrentHashMap<>();

    public InMemoryMcpExportRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    private Map<String, McpExportDefinition> byName() {
        return byNamespace.computeIfAbsent(scope.namespace().value(), namespace -> new ConcurrentSkipListMap<>());
    }

    @Override
    public Optional<McpExportDefinition> findByName(String name) {
        return Optional.ofNullable(byName().get(name));
    }

    @Override
    public List<McpExportDefinition> findAll() {
        return List.copyOf(byName().values());
    }

    @Override
    public void save(McpExportDefinition export) {
        byName().put(export.name(), export);
    }

    @Override
    public void deleteByName(String name) {
        byName().remove(name);
    }
}

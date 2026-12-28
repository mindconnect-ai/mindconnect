package ai.mindconnect.mcp.export.adapter.memory;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/** Exports held in memory, for a program that names them in code and keeps nothing between runs. */
public final class InMemoryMcpExportRepository implements McpExportRepository {

    private final Map<String, McpExportDefinition> byName = new ConcurrentSkipListMap<>();

    public InMemoryMcpExportRepository(List<McpExportDefinition> exports) {
        exports.forEach(this::save);
    }

    @Override
    public Optional<McpExportDefinition> findByName(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    @Override
    public List<McpExportDefinition> findAll() {
        return List.copyOf(byName.values());
    }

    @Override
    public void save(McpExportDefinition export) {
        byName.put(export.name(), export);
    }

    @Override
    public void deleteByName(String name) {
        byName.remove(name);
    }
}

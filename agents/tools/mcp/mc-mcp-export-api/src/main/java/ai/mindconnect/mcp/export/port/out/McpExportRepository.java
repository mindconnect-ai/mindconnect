package ai.mindconnect.mcp.export.port.out;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.mcp.export.domain.McpExportDefinition;

/** Where exports are kept. Like every store, bound to the one namespace its process serves. */
public interface McpExportRepository {

    Optional<McpExportDefinition> findByName(String name);

    /** All exports, ordered by name. */
    List<McpExportDefinition> findAll();

    /** Creates the export or replaces the one of its name. */
    void save(McpExportDefinition export);

    /** Removes an export; a missing one is not an error. */
    void deleteByName(String name);
}

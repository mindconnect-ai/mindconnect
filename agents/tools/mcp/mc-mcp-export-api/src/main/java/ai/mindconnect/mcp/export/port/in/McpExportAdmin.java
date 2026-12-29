package ai.mindconnect.mcp.export.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.mcp.export.domain.McpExportDefinition;

/**
 * What whoever administers the exports of a namespace does, for the caller of the current call: the
 * one place that asks whether they may, so no screen and no API decides it again.
 */
public interface McpExportAdmin {

    /** The exports the caller may see, ordered by name. */
    List<McpExportDefinition> all();

    Optional<McpExportDefinition> find(String name);

    /**
     * Creates the export or replaces the one of its name; refused unless the caller manages it.
     *
     * @throws IllegalArgumentException for an export without a workspace that names a tool working in a directory
     */
    void save(McpExportDefinition export);

    /** Removes the export; refused unless the caller manages it. A missing one is not an error. */
    void delete(String name);
}

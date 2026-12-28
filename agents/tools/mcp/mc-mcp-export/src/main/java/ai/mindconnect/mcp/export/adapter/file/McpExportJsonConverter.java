package ai.mindconnect.mcp.export.adapter.file;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * An export as the JSON document it is stored as, and back. Written by hand so that the stored
 * shape is its own and stays when a record gains a component.
 */
final class McpExportJsonConverter {

    private McpExportJsonConverter() {
    }

    static Map<String, Object> toDocument(McpExportDefinition export) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("name", export.name());
        document.put("description", export.description());
        document.put("workspace", export.workspace().name());
        document.put("tools", export.tools().stream().map(McpExportJsonConverter::toDocument).toList());
        return document;
    }

    private static Map<String, Object> toDocument(ToolBinding binding) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("name", binding.name());
        if (!binding.metadata().isEmpty()) {
            document.put("metadata", binding.metadata());
        }
        return document;
    }

    /** @throws IllegalArgumentException for a document that is no export */
    static McpExportDefinition toExport(Map<?, ?> document) {
        if (!(document.get("name") instanceof String name)) {
            throw new IllegalArgumentException("An MCP export needs a name");
        }
        List<?> tools = document.get("tools") instanceof List<?> listed ? listed : List.of();
        return new McpExportDefinition(name,
                document.get("description") instanceof String description ? description : "",
                tools.stream().map(McpExportJsonConverter::toBinding).toList(),
                document.get("workspace") instanceof String workspace
                        ? McpExportWorkspace.valueOf(workspace) : McpExportWorkspace.NONE);
    }

    private static ToolBinding toBinding(Object document) {
        if (!(document instanceof Map<?, ?> tool) || !(tool.get("name") instanceof String name)) {
            throw new IllegalArgumentException("A tool of an MCP export needs a name");
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (tool.get("metadata") instanceof Map<?, ?> stored) {
            stored.forEach((key, value) -> metadata.put(String.valueOf(key), value));
        }
        return new ToolBinding(name, false, metadata);
    }
}

package ai.mindconnect.mcp.export.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * An export as the JSON document every store keeps, and back. Written by hand so that the stored
 * shape is its own and stays when a record gains a component.
 */
public final class McpExportJsonConverter {

    private static final TypeReference<LinkedHashMap<String, Object>> METADATA = new TypeReference<>() { };

    private final ObjectMapper mapper;

    public McpExportJsonConverter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public ObjectNode toDocument(McpExportDefinition export) {
        ObjectNode document = mapper.createObjectNode();
        document.put("name", export.name());
        document.put("description", export.description());
        document.put("workspace", export.workspace().name());
        ArrayNode tools = document.putArray("tools");
        for (ToolBinding binding : export.tools()) {
            ObjectNode tool = tools.addObject();
            tool.put("name", binding.name());
            if (!binding.metadata().isEmpty()) {
                tool.set("metadata", mapper.valueToTree(binding.metadata()));
            }
        }
        return document;
    }

    /** @throws IllegalArgumentException for a document that is no export */
    public McpExportDefinition toExport(JsonNode document) {
        if (!document.path("name").isTextual()) {
            throw new IllegalArgumentException("An MCP export needs a name");
        }
        List<ToolBinding> tools = new ArrayList<>();
        document.path("tools").forEach(tool -> tools.add(toBinding(tool)));
        return new McpExportDefinition(document.get("name").asText(), document.path("description").asText(""),
                tools, McpExportWorkspace.valueOf(document.path("workspace").asText(McpExportWorkspace.NONE.name())));
    }

    private ToolBinding toBinding(JsonNode tool) {
        if (!tool.path("name").isTextual()) {
            throw new IllegalArgumentException("A tool of an MCP export needs a name");
        }
        Map<String, Object> metadata = tool.path("metadata").isObject()
                ? mapper.convertValue(tool.get("metadata"), METADATA) : Map.of();
        return new ToolBinding(tool.get("name").asText(), false, metadata);
    }
}

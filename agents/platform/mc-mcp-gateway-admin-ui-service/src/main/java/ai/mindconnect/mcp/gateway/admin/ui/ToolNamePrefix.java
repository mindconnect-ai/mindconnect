package ai.mindconnect.mcp.gateway.admin.ui;

import java.util.List;

import ai.mindconnect.mcp.gateway.domain.McpToolNamePrefix;

/**
 * MCP gateway admin UI: the tool name prefix its catalog screen suggests, which is the gateway's own
 * suggestion.
 */
final class ToolNamePrefix {

    private ToolNamePrefix() {
    }

    static String suggest(String entryId, List<String> toolNames) {
        return McpToolNamePrefix.suggest(entryId, toolNames);
    }

    static String normalise(String value) {
        return McpToolNamePrefix.normalise(value);
    }
}

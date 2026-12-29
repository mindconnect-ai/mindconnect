package ai.mindconnect.mcp.export.domain;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * A tool as an export lists it for one caller.
 *
 * @param changesThings what the tool or its binding says of itself; a hint the client asks its own user
 *                      by, since the server asks nobody
 */
public record McpExportedTool(ToolDefinition definition, boolean changesThings) {
}

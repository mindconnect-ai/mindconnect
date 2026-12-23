package ai.mindconnect.agent.api.service.mcp;

import java.util.List;

import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.domain.McpTool;

/** What connecting to a server found, before anything is stored: whether it answered, and the tools it offers. */
public record McpProbeView(boolean ok, String message, List<McpTool> tools, long durationMillis) {

    static McpProbeView of(McpProbeResult result) {
        return new McpProbeView(result.ok(), result.message(), result.tools(), result.durationMs());
    }
}

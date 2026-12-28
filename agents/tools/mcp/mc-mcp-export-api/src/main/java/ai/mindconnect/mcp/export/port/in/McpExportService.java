package ai.mindconnect.mcp.export.port.in;

import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;

/**
 * What an MCP endpoint of ours does for a signed-in caller. Every call stands alone: nothing is kept
 * between two of them but what the tools themselves keep, and the server never asks the caller back.
 */
public interface McpExportService {

    /**
     * The export's tools this caller may use and no permission rule denies or makes ask.
     *
     * @throws UnknownMcpExportException for a name no export has
     */
    List<McpExportedTool> tools(String export, UserId caller);

    /**
     * Runs one tool of the export. A tool the caller is not listed answers as a failed call, and so
     * does one that asks back or hands on to an agent: nobody is there to go on with either.
     *
     * @throws UnknownMcpExportException for a name no export has
     */
    ToolOutput.Completed call(String export, UserId caller, ToolCall call);
}

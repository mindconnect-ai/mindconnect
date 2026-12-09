package ai.mindconnect.mcp.proxy;

import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpTool;

import java.util.List;
import java.util.Map;

/**
 * Thin facade over the official MCP Java SDK, so a major SDK bump hits only
 * here: callers see {@link McpProxy}, {@link McpTool} and {@link McpResult}.
 * The caller brings finished values; the proxy resolves no credentials.
 */
public interface McpProxy {

    /** One-shot: connect, {@code tools/list}, tear down. */
    List<McpTool> listTools(McpEndpoint endpoint);

    /** One-shot: connect, {@code tools/call}, tear down. */
    McpResult callTool(McpEndpoint endpoint, String toolName, Map<String, Object> args);

    /**
     * A persistent connection for several calls to one server, saving a start
     * or handshake per call; the caller closes it.
     */
    McpConnection connect(McpEndpoint endpoint);
}

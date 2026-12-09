package ai.mindconnect.mcp.gateway.port.in;

import java.util.List;
import java.util.Map;

import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.domain.McpGatewayException;
import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.mcp.gateway.domain.McpTool;

/**
 * Access to the MCP servers of this installation: which ones there are,
 * what they can do, and how to call them.
 *
 * <p>Everything it hands out is data, no connections or live objects, so the
 * gateway can live in this JVM or on a server of its own.
 *
 * <p>{@link #servers()} and {@link #tools(McpServerId)} are called often and
 * must not spawn a server per call. An unreachable server must not take the
 * catalog down: only {@link #call} fails.
 */
public interface McpGateway {

    /**
     * Every enabled registration. Cheap and side-effect free — no server is
     * contacted.
     */
    List<McpServerInfo> servers();

    /**
     * The sub-tools of one server, discovered from the server itself and
     * cached. Empty when the server is unknown, disabled or unreachable — a
     * catalog must render either way.
     */
    List<McpTool> tools(McpServerId server);

    /**
     * Changes whenever the set of servers or their tools might have — a
     * saved registration, a deleted one, a dropped discovery cache.
     *
     * <p>So a caller can hold its own view of the catalog and notice a change
     * cheaply; an implementation must answer without contacting any MCP server.
     */
    long catalogVersion();

    /**
     * Runs one tool of one server on behalf of {@code caller}.
     *
     * @throws McpGatewayException when the server cannot be reached or the
     *         call breaks down; a rejection by the server itself comes back
     *         as a result with {@link McpResult#isError()} set.
     */
    McpResult call(McpCaller caller, McpServerId server, String toolName, Map<String, Object> arguments);

    /**
     * Releases everything held for this caller's connection key — connections,
     * containers. Idempotent, and safe to call for a key that never used a
     * tool.
     *
     * <p>A session that is never deleted is never released this way, so
     * implementations still need an idle timeout.
     */
    void release(McpCaller caller);
}

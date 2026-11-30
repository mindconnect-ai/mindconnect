package ai.mindconnect.agent.tools.mcp;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * One agent tool standing for one sub-tool of one MCP server. Name,
 * description and schema all come from the server's own {@code tools/list} —
 * there is no hand-written wrapper per sub-tool, and none should be added.
 *
 * <p>Grown out of the gmail module's adapter; the connection handling that
 * used to sit here now lives behind {@link McpGateway}.
 *
 * <p>Built without demanding a caller: the tool catalog resolves a tool
 * with no user and no session just to read its description and schema, and
 * a metadata question must not require the means to make a call. The
 * provider hands over the {@link McpCaller} the calls go out as, or none when
 * there is nothing to call through.
 *
 * <p>Every failure comes back as text starting with {@code Error:}. That is
 * the prefix the tool-call worker, the chat's call history and the workflow
 * tool step read a failure by; any other wording counts as a result, so the
 * chat would show the call as successful and a workflow step would carry on
 * with the complaint as its output.
 */
final class McpToolAdapter implements Tool {

    private static final Logger log = LoggerFactory.getLogger(McpToolAdapter.class);

    private final McpGateway gateway;
    private final McpCaller caller;
    private final McpServerId serverId;
    private final String agentToolName;
    private final String subToolName;
    private final String description;
    private final Map<String, Object> inputSchema;

    McpToolAdapter(McpGateway gateway,
                   McpCaller caller,
                   McpServerId serverId,
                   String agentToolName,
                   String subToolName,
                   String description,
                   Map<String, Object> inputSchema) {
        this.gateway = gateway;
        this.caller = caller;
        this.serverId = serverId;
        this.agentToolName = agentToolName;
        this.subToolName = subToolName;
        this.description = description;
        this.inputSchema = inputSchema;
    }

    /** What a server's tool does is the server's: nothing here tells one that only reads from one that changes things. */
    @Override
    public boolean needsApproval() {
        return true;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(agentToolName, description, inputSchema);
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        if (caller == null) {
            // Resolved for a caller outside any agent session: a workflow started
            // from the workflow admin or the REST API. Its connections would have
            // no lifetime anybody ends, so there is nothing to call through.
            return "Error: " + agentToolName + " needs an agent session — an MCP tool runs in a chat, "
                    + "in a workflow started from one or in an agent loop, not in a run started for "
                    + "somebody outside a session.";
        }
        try {
            McpResult result = gateway.call(caller, serverId, subToolName, arguments);
            if (result.isError()) {
                log.warn("{} → {}/{} returned an error: {}",
                        agentToolName, serverId, subToolName, result.asString());
                return "Error: the MCP server reported: " + result.asString();
            }
            String text = result.asString();
            // An MCP server may answer "nothing found" with an empty text
            // part. Handing "" to the LLM gives it no signal and invites
            // retries and invented calls — name the empty outcome instead.
            if (text == null || text.isBlank()) {
                return "No results. The tool ran successfully but found nothing for the given arguments.";
            }
            return text;
        } catch (RuntimeException e) {
            log.error("{} → {}/{} failed", agentToolName, serverId, subToolName, e);
            return "Error: " + e.getMessage();
        }
    }
}

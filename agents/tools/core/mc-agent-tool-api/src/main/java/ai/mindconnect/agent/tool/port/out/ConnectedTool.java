package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.BoundConnections;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;

/**
 * A tool that runs on an account the user attached.
 *
 * <p>It is handed the connection rather than looking it up, so choosing among
 * the user's accounts for {@link ConnectionSpec#params()}, falling back to the
 * default and answering a call with no account happen once, in the decorator
 * the registry wraps around it, not in every tool.
 */
public interface ConnectedTool extends Tool {

    /** The tool's work, on the accounts this call was pointed at; the call no longer names them. */
    ToolOutput execute(ToolCall call, BoundConnections connections);

    /**
     * Never called by the registry: a {@code ConnectedTool} is always wrapped,
     * and the wrapper calls the two-argument form. Reachable only by a caller
     * that built the tool itself and skipped the wrapping.
     */
    @Override
    default ToolOutput execute(ToolCall call) {
        throw new IllegalStateException(definition().name() + " needs a connection; it was resolved without one");
    }
}

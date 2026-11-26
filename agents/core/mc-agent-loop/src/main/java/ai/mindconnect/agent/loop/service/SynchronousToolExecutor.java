package ai.mindconnect.agent.loop.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Runs the tools a {@link ToolResolver} names, on the loop's thread, whatever
 * kind of tool they are. The loop asks for a result in the round after it
 * dispatched the call, so a tool that has returned is kept until then; nothing
 * runs in the background, so there is nothing to cancel.
 */
public final class SynchronousToolExecutor implements AgentRoundToolExecutor {

    private final ToolResolver tools;
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();

    public SynchronousToolExecutor(ToolResolver tools) {
        this.tools = tools;
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCalls.Call call) {
        results.put(call.callId(), tools.resolve(call.name())
                .map(tool -> run(tool, call.arguments()))
                .orElseGet(() -> ToolResult.failed("No tool named " + call.name())));
    }

    @Override
    public ToolResult result(String sessionId, String callId) {
        ToolResult result = results.remove(callId);
        return result == null ? new ToolResult.Lost("never dispatched") : result;
    }

    @Override
    public void cancel(String requestId) {
        // A call is over when execute returns.
    }

    private static ToolResult run(Tool tool, Map<String, Object> arguments) {
        try {
            return ToolResult.ok(tool.execute(arguments));
        } catch (RuntimeException e) {
            return ToolResult.failed(e.getMessage());
        }
    }
}

package ai.mindconnect.agent.loop.adapter.function;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;

/**
 * Runs {@link FunctionTool}s on the loop's thread. The loop asks for a result in
 * the round after it dispatched the call, so a function that has returned is
 * simply kept until then; nothing runs in the background, so there is nothing
 * to cancel.
 */
public final class FunctionToolExecutor implements AgentRoundToolExecutor {

    private final Map<String, FunctionTool> tools = new LinkedHashMap<>();
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();

    public FunctionToolExecutor(List<FunctionTool> tools) {
        tools.forEach(tool -> this.tools.put(tool.definition().name(), tool));
    }

    /** What to offer the model: the definitions of every tool, in the order given. */
    public List<ToolDefinition> definitions() {
        return tools.values().stream().map(FunctionTool::definition).toList();
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCalls.Call call) {
        FunctionTool tool = tools.get(call.name());
        results.put(call.callId(), tool == null
                ? ToolResult.failed("No tool named " + call.name())
                : run(tool, call.arguments()));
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

    private static ToolResult run(FunctionTool tool, Map<String, Object> arguments) {
        try {
            return ToolResult.ok(tool.function().apply(arguments));
        } catch (RuntimeException e) {
            return ToolResult.failed(e.getMessage());
        }
    }
}

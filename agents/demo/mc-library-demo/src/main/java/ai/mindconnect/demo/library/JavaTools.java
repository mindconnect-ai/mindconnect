package ai.mindconnect.demo.library;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.llm.runtime.api.domain.ToolDefinition;

/**
 * Tools as plain Java functions, run on the loop's thread. The loop asks for a
 * result in the round after it dispatched the call, so a function that has
 * returned is simply kept until then.
 */
final class JavaTools implements AgentRoundToolExecutor {

    /** One tool: what the model reads about it, and the function that answers. */
    record Tool(ToolDefinition definition, Function<Map<String, Object>, String> function) { }

    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();

    JavaTools(List<Tool> tools) {
        tools.forEach(tool -> this.tools.put(tool.definition().name(), tool));
    }

    List<ToolDefinition> definitions() {
        return tools.values().stream().map(Tool::definition).toList();
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCalls.Call call) {
        Tool tool = tools.get(call.name());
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
        // Nothing runs in the background: a call is over when execute returns.
    }

    private static ToolResult run(Tool tool, Map<String, Object> arguments) {
        try {
            return ToolResult.ok(tool.function().apply(arguments));
        } catch (RuntimeException e) {
            return ToolResult.failed(e.getMessage());
        }
    }
}

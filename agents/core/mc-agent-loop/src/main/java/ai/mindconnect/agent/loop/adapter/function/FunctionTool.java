package ai.mindconnect.agent.loop.adapter.function;

import java.util.Map;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * A tool that is a plain Java function: what the model reads about it, and the
 * function that answers a call with the call's arguments. What the function
 * returns is the tool result; what it throws, a failed one.
 */
public record FunctionTool(ToolDefinition definition, Function<Map<String, Object>, String> function) {
}

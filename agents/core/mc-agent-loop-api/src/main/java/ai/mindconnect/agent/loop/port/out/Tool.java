package ai.mindconnect.agent.loop.port.out;

import java.util.Map;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * A tool the model may call: what the model reads about it, and what answers a
 * call. What {@link #execute} returns is the tool result; what it throws, a
 * failed one.
 */
public interface Tool {

    ToolDefinition definition();

    String execute(Map<String, Object> arguments);

    /** A tool that is a plain Java function. */
    static Tool of(ToolDefinition definition, Function<Map<String, Object>, String> function) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public String execute(Map<String, Object> arguments) {
                return function.apply(arguments);
            }
        };
    }
}

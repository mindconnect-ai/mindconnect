package ai.mindconnect.agent.loop.port.out;

import java.util.Map;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;

/**
 * A tool the model may call: what the model reads about it, and what answers a
 * call. A tool that needs to know for whom or where it works is given that
 * when it is made, so a call carries only what the model said — and a tool
 * written for a bare loop runs unchanged in a session.
 */
public interface Tool {

    ToolDefinition definition();

    /**
     * Runs the call to its end. An error the model should read is a failed
     * output; what the tool throws, the executor turns into one.
     */
    ToolOutput execute(ToolCall call);

    /** A tool that is a plain Java function: what it returns is the result, what it throws a failed one. */
    static Tool of(ToolDefinition definition, Function<Map<String, Object>, String> function) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(function.apply(call.arguments()));
            }
        };
    }
}

package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.schema.SchemaValidator;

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

    /**
     * A tool that is a plain Java function, its arguments stated as a {@link Schema}. A call whose
     * arguments do not match the schema — a required one missing, a number where a string belongs —
     * fails with what is wrong before the function runs, so the function may read what the schema
     * promises: {@code (String) arguments.get("zone")} for a required string.
     */
    static Tool of(String name, String description, Schema parameter, Function<Map<String, Object>, String> function) {
        ToolDefinition definition = ToolDefinition.of(name, description, parameter);
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                List<String> wrong = SchemaValidator.validate(parameter, call.arguments());
                return wrong.isEmpty()
                        ? ToolOutput.ok(function.apply(call.arguments()))
                        : ToolOutput.failed("Error: the arguments do not fit the tool — " + String.join("; ", wrong));
            }
        };
    }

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

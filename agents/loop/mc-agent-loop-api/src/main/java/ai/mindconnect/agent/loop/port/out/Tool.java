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
     * Whether the tool changes something outside the conversation — runs a command, writes a file,
     * sends a mail — so that a call of it waits for a person's approval where no permission rule and
     * no choice for un-ruled tools says otherwise. A tool that only reads keeps the default. A tool
     * that wraps another answers what the wrapped one answers.
     */
    default boolean needsApproval() {
        return false;
    }

    /**
     * {@code tool} as one that changes things: its calls wait for approval unless a rule allows them.
     * For a tool made with {@link #of} that writes, sends or runs something.
     */
    static Tool needingApproval(Tool tool) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return tool.definition();
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return tool.execute(call);
            }

            @Override
            public boolean needsApproval() {
                return true;
            }
        };
    }

    /**
     * A tool that is a plain Java function, its arguments stated as a {@link Schema}. A call whose
     * arguments do not match the schema — a required one missing, a number where a string belongs —
     * fails with what is wrong before the function runs, so the function may read what the schema
     * promises: {@code (String) arguments.get("zone")} for a required string.
     */
    static Tool of(String name, String description, Schema parameter, Function<Map<String, Object>, String> function) {
        return checked(ToolDefinition.of(name, description, parameter), parameter, function);
    }

    /**
     * A tool that is a plain Java function, described by a {@link ToolDefinition}. Its arguments are
     * checked against the definition's schema as with {@link #of(String, String, Schema, Function)},
     * read as a {@link Schema} ({@link Schema#fromMap}): types, required fields, enums, array items and
     * object fields. {@code Schema} does not know alternatives ({@code anyOf}) or a list of types, so a
     * tool whose arguments are described that way, such as one that forwards them to another system,
     * implements {@code Tool} itself.
     * What the function returns is the result, what it throws a failed one.
     */
    static Tool of(ToolDefinition definition, Function<Map<String, Object>, String> function) {
        return checked(definition, Schema.fromMap(definition.parametersSchema()), function);
    }

    private static Tool checked(ToolDefinition definition, Schema parameter,
                                Function<Map<String, Object>, String> function) {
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
}

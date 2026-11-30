package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.schema.Schema;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Both forms of {@code Tool.of} check the arguments against the schema before the function runs. */
class ToolOfTest {

    private static final Schema ZONE = Schema.object()
            .prop("zone", Schema.string()).require("zone");

    private final Tool fromSchema = Tool.of("current_time", "The time in a zone.", ZONE,
            arguments -> "time in " + arguments.get("zone"));

    private final Tool fromDefinition = Tool.of(new ToolDefinition("current_time", "The time in a zone.",
                    Map.of("type", "object",
                            "properties", Map.of("zone", Map.of("type", "string")),
                            "required", List.of("zone"))),
            arguments -> "time in " + arguments.get("zone"));

    @Test
    void arguments_that_fit_reach_the_function_in_both_forms() {
        ToolCall call = new ToolCall("c1", "current_time", Map.of("zone", "Europe/Berlin"));

        assertThat(fromSchema.execute(call)).isEqualTo(ToolOutput.ok("time in Europe/Berlin"));
        assertThat(fromDefinition.execute(call)).isEqualTo(ToolOutput.ok("time in Europe/Berlin"));
    }

    @Test
    void a_missing_required_argument_fails_in_both_forms_before_the_function_runs() {
        ToolCall call = new ToolCall("c1", "current_time", Map.of());

        assertThat(fromSchema.execute(call)).isEqualTo(fromDefinition.execute(call));
        assertThat(fromDefinition.execute(call)).isInstanceOfSatisfying(ToolOutput.Completed.class, failed -> {
            assertThat(failed.failed()).isTrue();
            assertThat(failed.text()).contains("zone");
        });
    }

    @Test
    void an_argument_of_the_wrong_type_fails_in_both_forms() {
        ToolCall call = new ToolCall("c1", "current_time", Map.of("zone", 42));

        assertThat(fromSchema.execute(call)).isEqualTo(fromDefinition.execute(call));
        assertThat(fromDefinition.execute(call)).isInstanceOfSatisfying(ToolOutput.Completed.class, failed -> {
            assertThat(failed.failed()).isTrue();
            assertThat(failed.text()).contains("zone", "string");
        });
    }

    @Test
    void a_definition_without_properties_takes_any_arguments() {
        Tool open = Tool.of(new ToolDefinition("echo", "Says it back.", Map.of()), arguments -> "ok");

        assertThat(open.execute(new ToolCall("c1", "echo", Map.of("anything", List.of(1, 2)))))
                .isEqualTo(ToolOutput.ok("ok"));
    }
}

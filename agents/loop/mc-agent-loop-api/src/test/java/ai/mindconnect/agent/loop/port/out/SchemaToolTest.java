package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.schema.Schema;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A tool stated with a Schema: the same definition as the hand-written map, and arguments checked against it. */
class SchemaToolTest {

    private static final Schema ZONE = Schema.object()
            .prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris")).require("zone");

    private final Tool currentTime = Tool.of("current_time", "The current local time in a time zone.", ZONE,
            arguments -> "time in " + arguments.get("zone"));

    @Test
    void the_definition_holds_the_json_schema_a_hand_written_map_would() {
        assertThat(currentTime.definition()).isEqualTo(new ToolDefinition("current_time",
                "The current local time in a time zone.",
                Map.of("type", "object",
                        "properties", Map.of("zone", Map.of("type", "string",
                                "description", "IANA time zone, such as Europe/Paris")),
                        "required", List.of("zone"))));
    }

    @Test
    void arguments_that_fit_reach_the_function() {
        assertThat(currentTime.execute(ToolCall.of("c1", "current_time", Map.of("zone", "Europe/Berlin"))))
                .isEqualTo(ToolOutput.ok("time in Europe/Berlin"));
    }

    @Test
    void arguments_that_do_not_fit_fail_with_what_is_wrong_before_the_function_runs() {
        ToolOutput missing = currentTime.execute(ToolCall.of("c1", "current_time", Map.of()));
        ToolOutput wrongType = currentTime.execute(ToolCall.of("c2", "current_time", Map.of("zone", 42)));

        assertThat(missing).isInstanceOfSatisfying(ToolOutput.Completed.class, failed -> {
            assertThat(failed.failed()).isTrue();
            assertThat(failed.text()).contains("zone");
        });
        assertThat(wrongType).isInstanceOfSatisfying(ToolOutput.Completed.class, failed -> {
            assertThat(failed.failed()).isTrue();
            assertThat(failed.text()).contains("zone", "string");
        });
    }

    @Test
    void a_turn_context_needs_no_listener() {
        TurnContext turn = TurnContext.of(new TurnJournal() {
            @Override public List<TurnMessage> load() { return List.of(); }
            @Override public List<TurnMessage> append(
                    List<TurnMessage> messages) { return messages; }
            @Override public TurnMessage updateMessageMetadata(String messageId,
                    UnaryOperator<Map<String, Object>> change) {
                throw new IllegalArgumentException("There is no message " + messageId);
            }
            @Override public boolean cancelRequested() { return false; }
        });

        assertThat(turn.turnEventListener()).isNotNull();
        assertThat(turn.sessionId()).isEqualTo(SessionId.of("local"));
    }
}

package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Two calls the same JSON would write compare equal by their canonical arguments, however their numbers were read. */
class ToolCallTest {

    @Test
    void numbers_read_back_in_another_type_give_the_same_canonical_arguments() {
        ToolCall fromModel = ToolCall.of("c1", "page", Map.of("page", 3, "scale", 1.5,
                "range", List.of(1, 2), "filter", Map.of("max", 10)));
        ToolCall fromStore = ToolCall.of("c2", "page", Map.of("page", 3L, "scale", 1.50d,
                "range", List.of(1L, 2L), "filter", Map.of("max", 10.0)));

        assertThat(fromModel.arguments()).isNotEqualTo(fromStore.arguments());
        assertThat(fromModel.canonicalArguments()).isEqualTo(fromStore.canonicalArguments());
    }

    @Test
    void other_values_still_differ() {
        assertThat(ToolCall.of("c1", "page", Map.of("page", 3)).canonicalArguments())
                .isNotEqualTo(ToolCall.of("c2", "page", Map.of("page", 4)).canonicalArguments())
                .isNotEqualTo(ToolCall.of("c3", "page", Map.of("page", "3")).canonicalArguments());
    }

    @Test
    void a_call_made_or_stored_without_its_tool_stands_for_its_own_name() {
        assertThat(ToolCall.of("c1", "page", Map.of()).tool()).isEqualTo("page");
        assertThat(new ToolCall("c1", "page", Map.of(), null).tool()).isEqualTo("page");
        assertThat(ToolCall.of("c1", "read_howto", Map.of()).withTool("skill").tool()).isEqualTo("skill");
    }

    @Test
    void a_stored_message_keeps_the_tool_of_its_calls_and_one_stored_before_reads_as_its_names() {
        TurnMessageConverter converter = new TurnMessageConverter();
        TurnMessage said = TurnMessage.toolCalls(List.of(ToolCall.of("c1", "read_howto", Map.of()).withTool("skill")));

        assertThat(converter.fromJson(converter.toJson(said)).toolCalls().getFirst().tool()).isEqualTo("skill");

        Map<String, Object> before = Map.of("type", "TOOL_CALL", "content", List.of(), "metadata", Map.of(),
                "toolCalls", List.of(Map.of("callId", "c1", "toolName", "read_howto", "arguments", Map.of())));
        assertThat(converter.fromJson(before).toolCalls().getFirst().tool()).isEqualTo("read_howto");
    }
}

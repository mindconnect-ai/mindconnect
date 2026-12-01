package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Two calls the same JSON would write compare equal by their canonical arguments, however their numbers were read. */
class ToolCallTest {

    @Test
    void numbers_read_back_in_another_type_give_the_same_canonical_arguments() {
        ToolCall fromModel = new ToolCall("c1", "page", Map.of("page", 3, "scale", 1.5,
                "range", List.of(1, 2), "filter", Map.of("max", 10)));
        ToolCall fromStore = new ToolCall("c2", "page", Map.of("page", 3L, "scale", 1.50d,
                "range", List.of(1L, 2L), "filter", Map.of("max", 10.0)));

        assertThat(fromModel.arguments()).isNotEqualTo(fromStore.arguments());
        assertThat(fromModel.canonicalArguments()).isEqualTo(fromStore.canonicalArguments());
    }

    @Test
    void other_values_still_differ() {
        assertThat(new ToolCall("c1", "page", Map.of("page", 3)).canonicalArguments())
                .isNotEqualTo(new ToolCall("c2", "page", Map.of("page", 4)).canonicalArguments())
                .isNotEqualTo(new ToolCall("c3", "page", Map.of("page", "3")).canonicalArguments());
    }
}

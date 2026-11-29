package ai.mindconnect.agent.loop.port.out;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;

class ToolResolverTest {

    private static final ToolDefinition CLOCK = new ToolDefinition("clock", "The time.", Map.of("type", "object"));
    private static final Tool TOOL = Tool.of(CLOCK, arguments -> "12:00");

    @Test
    void offersTheDefinitionsOfAFixedSet() {
        assertThat(ToolResolver.of(List.of(TOOL)).toolDefinitions()).containsExactly(CLOCK);
    }

    @Test
    void resolvesAToolByNameAndNothingElse() {
        ToolResolver resolver = ToolResolver.of(List.of(TOOL));

        assertThat(resolver.resolve("clock")).hasValueSatisfying(tool -> assertThat(tool.execute(new ToolCall("c1", "clock", Map.of()))).isEqualTo(ToolOutput.ok("12:00")));
        assertThat(resolver.resolve("calendar")).isEmpty();
    }
}

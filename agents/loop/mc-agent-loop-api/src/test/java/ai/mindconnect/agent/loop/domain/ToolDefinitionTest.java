package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ToolDefinitionTest {

    @Test
    void keepsTheSchemaAsItWasGiven() {
        Map<String, Object> schema = new HashMap<>(Map.of("type", "object"));

        ToolDefinition definition = new ToolDefinition("current_time", "The time.", schema);
        schema.put("required", "zone");

        assertThat(definition.parametersSchema()).containsExactly(Map.entry("type", "object"));
        assertThatThrownBy(() -> definition.parametersSchema().put("x", 1))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

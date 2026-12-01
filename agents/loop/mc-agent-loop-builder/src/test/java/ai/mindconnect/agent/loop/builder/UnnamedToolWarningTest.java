package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

class UnnamedToolWarningTest {

    private final AgentDefinition assistant = AgentDefinition.of("assistant", "Helps", "Help.");

    @Test
    void a_tool_no_agent_names_is_warned_of() {
        UnnamedToolWarning warning = new UnnamedToolWarning(() -> List.of("weather", "clock"));

        assertThat(warning.check(List.of(assistant.withTools(List.of("clock"))))).containsExactly("weather");
    }

    @Test
    void a_tool_a_sub_agent_names_is_not_warned_of() {
        UnnamedToolWarning warning = new UnnamedToolWarning(() -> List.of("weather"));
        AgentDefinition forecaster = AgentDefinition.of("forecaster", "Forecasts", "Forecast.")
                .withTools(List.of("weather"));

        assertThat(warning.check(List.of(assistant, forecaster))).isEmpty();
    }

    @Test
    void it_warns_once_and_not_at_every_turn() {
        UnnamedToolWarning warning = new UnnamedToolWarning(() -> List.of("weather"));

        assertThat(warning.check(List.of(assistant))).containsExactly("weather");
        assertThat(warning.check(List.of(assistant))).isEmpty();
    }
}

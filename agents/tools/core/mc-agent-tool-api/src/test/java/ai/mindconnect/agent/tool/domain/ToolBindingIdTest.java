package ai.mindconnect.agent.tool.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolBinding;

class ToolBindingIdTest {

    @Test
    void aStoredEntryStaysAsItWasStored() {
        ToolBinding stored = new ToolBinding("bash", true, Map.of("toolBindingId", "b-1",
                "overrides", Map.of("baseDir", "/srv"), "needsApproval", true));

        assertThat(ToolBindingId.entry(stored)).isEqualTo(stored);
    }

    @Test
    void anEntryStoredUnderTheEarlierKeyKeepsItsIdUnderTheCurrentOne() {
        ToolBinding stored = new ToolBinding("bash", false, Map.of("agentToolId", "b-1"));

        assertThat(ToolBindingId.entry(stored).metadata())
                .isEqualTo(Map.of("agentToolId", "b-1", "toolBindingId", "b-1", "overrides", Map.of()));
    }

    @Test
    void aNewEntryHasAFreshIdAndNothingConfigured() {
        ToolBinding entry = ToolBindingId.entry("web_search");

        assertThat(entry.name()).isEqualTo("web_search");
        assertThat(entry.metadata()).containsOnlyKeys("toolBindingId", "overrides");
        assertThat(entry.overrides()).isEmpty();
        assertThat(ToolBindingId.entry("web_search").metadata().get("toolBindingId"))
                .isNotEqualTo(entry.metadata().get("toolBindingId"));
    }
}

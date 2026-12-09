package ai.mindconnect.agent.management.initialdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;

class AgentFieldMapperTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentFieldMapper fields = new AgentFieldMapper(mapper);

    @Test
    void a_seed_that_says_nothing_about_memory_takes_a_stored_setting_away_when_it_is_applied() {
        ManagedAgent stored = agent(Map.of(AgentDefinition.AGENT_ID, "a1", MemoryPlugin.MEMORY, Map.of("strategy", "none")));
        ManagedAgent seed = agent(Map.of(AgentDefinition.AGENT_ID, "a1"));

        assertThat(FieldChange.between(fields.toFields(stored), fields.toFields(seed), mapper))
                .singleElement().satisfies(change -> {
                    assertThat(change.field()).isEqualTo(MemoryPlugin.MEMORY);
                    assertThat(change.before()).contains("none");
                    assertThat(change.after()).isNull();
                });
        assertThat(fields.withFields(stored, fields.toFields(seed)).definition().metadata())
                .doesNotContainKey(MemoryPlugin.MEMORY);
    }

    private static ManagedAgent agent(Map<String, Object> metadata) {
        return new ManagedAgent(AgentId.of("a1"), AgentDefinition.builder()
                .name("url-reader")
                .description("Reads a page.")
                .instructions("You read.")
                .model("any")
                .maxRounds(5)
                .metadata(metadata)
                .build(), Optional.empty(), Optional.empty(), Optional.empty(),
                ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 0);
    }
}

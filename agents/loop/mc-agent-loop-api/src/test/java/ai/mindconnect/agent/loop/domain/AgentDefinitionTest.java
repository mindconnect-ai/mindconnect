package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class AgentDefinitionTest {

    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Leads.")
            .withInstructions("You lead.");

    @Test
    void an_agent_names_no_sub_agent_and_may_load_every_skill_until_told_otherwise() {
        assertThat(LEAD.subAgents()).isEmpty();
        assertThat(LEAD.skills()).isEmpty();
    }

    @Test
    void sub_agents_and_skills_given_replace_the_ones_before() {
        AgentDefinition lead = LEAD.withSubAgents(List.of("researcher", "writer")).withSkills(List.of("citations"))
                .withSubAgents(List.of("checker")).withSkills(List.of("summaries"));

        assertThat(lead.subAgents()).containsExactly("checker");
        assertThat(lead.skills()).contains(List.of("summaries"));
    }

    @Test
    void no_skill_is_a_choice_of_its_own_and_every_skill_undoes_any_choice() {
        assertThat(LEAD.withSkills(List.of()).skills()).contains(List.of());
        assertThat(LEAD.withSkills(List.of("citations")).withEverySkill().skills()).isEmpty();
    }

    @Test
    void sub_agents_and_skills_are_kept_under_the_keys_stored_agents_carry() {
        AgentDefinition lead = LEAD.withSubAgents(List.of("researcher")).withSkills(List.of());

        assertThat(lead.metadata()).isEqualTo(Map.of("subAgents", List.of("researcher"), "skills", List.of()));
        assertThat(AgentDefinition.of("lead", "any")
                .withMaxRounds(5)
                .withMetadata("subAgents", List.of("researcher"))
                .withMetadata("skills", List.of("citations")).skills())
                .isEqualTo(Optional.of(List.of("citations")));
    }

    @Test
    void tools_given_one_by_one_are_the_same_as_tools_given_as_a_list() {
        assertThat(LEAD.withTools("file_read", "bash", "file_read").tools())
                .isEqualTo(LEAD.withTools(List.of("file_read", "bash")).tools());
        assertThat(LEAD.withTools("bash").withTools().tools()).isEmpty();
    }

    @Test
    void an_agent_without_name_and_model_is_refused_naming_both() {
        assertThatThrownBy(() -> AgentDefinition.of(" ", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("AgentDefinition is missing: name, model");
        assertThatThrownBy(() -> LEAD.withModelSettings(ModelSettings.NONE))
                .hasMessage("AgentDefinition is missing: model");
        assertThatThrownBy(() -> LEAD.withName(null))
                .hasMessage("AgentDefinition is missing: name");
    }

    @Test
    void a_changed_copy_keeps_the_rest_and_the_model_keeps_the_other_settings() {
        AgentDefinition tuned = LEAD.withModelSettings(ModelSettings.of("any").withTemperature(0.2)
                        .withMaxOutputTokens(100).withReasoningEffort("low"))
                .withTools("bash").withMetadata("memory", Map.of("strategy", "full"));

        assertThat(tuned.withName("lead")).isEqualTo(tuned);
        assertThat(tuned.withModel("other").modelSettings())
                .isEqualTo(ModelSettings.of("other").withTemperature(0.2).withMaxOutputTokens(100).withReasoningEffort("low"));
        assertThat(tuned.withMetadata("memory", null).metadata()).isEmpty();
    }
}

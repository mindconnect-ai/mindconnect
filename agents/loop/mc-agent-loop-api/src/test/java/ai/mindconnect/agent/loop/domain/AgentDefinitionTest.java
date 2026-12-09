package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class AgentDefinitionTest {

    private static final AgentDefinition LEAD = AgentDefinition.builder()
            .name("lead")
            .description("Leads.")
            .instructions("You lead.")
            .model("any")
            .build();

    @Test
    void an_agent_names_no_sub_agent_and_may_load_every_skill_until_told_otherwise() {
        assertThat(LEAD.subAgents()).isEmpty();
        assertThat(LEAD.skills()).isEmpty();
    }

    @Test
    void sub_agents_and_skills_given_replace_the_ones_before() {
        AgentDefinition lead = LEAD.toBuilder().subAgents(List.of("researcher", "writer")).skills(List.of("citations"))
                .subAgents(List.of("checker")).skills(List.of("summaries")).build();

        assertThat(lead.subAgents()).containsExactly("checker");
        assertThat(lead.skills()).contains(List.of("summaries"));
    }

    @Test
    void no_skill_is_a_choice_of_its_own_and_every_skill_undoes_any_choice() {
        assertThat(LEAD.toBuilder().skills(List.of()).build().skills()).contains(List.of());
        assertThat(LEAD.toBuilder().skills(List.of("citations")).everySkill().build().skills()).isEmpty();
    }

    @Test
    void sub_agents_and_skills_are_kept_under_the_keys_stored_agents_carry() {
        AgentDefinition lead = LEAD.toBuilder().subAgents(List.of("researcher")).skills(List.of()).build();

        assertThat(lead.metadata()).isEqualTo(Map.of("subAgents", List.of("researcher"), "skills", List.of()));
        assertThat(AgentDefinition.builder()
                .name("lead")
                .model("any")
                .maxRounds(5)
                .metadata("subAgents", List.of("researcher"))
                .metadata("skills", List.of("citations"))
                .build().skills())
                .isEqualTo(Optional.of(List.of("citations")));
    }

    @Test
    void tools_given_one_by_one_are_the_same_as_tools_given_as_a_list() {
        assertThat(LEAD.toBuilder().tools("file_read", "bash", "file_read").build().tools())
                .isEqualTo(LEAD.toBuilder().tools(List.of("file_read", "bash")).build().tools());
        assertThat(LEAD.toBuilder().tools("bash").tools().build().tools()).isEmpty();
    }

    @Test
    void an_agent_without_name_and_model_is_refused_naming_both() {
        assertThatThrownBy(() -> AgentDefinition.builder().name(" ").build())
                .isInstanceOf(IllegalArgumentException.class).hasMessage("AgentDefinition is missing: name, model");
        assertThatThrownBy(() -> AgentDefinition.builder().name("lead").modelSettings(null).build())
                .hasMessage("AgentDefinition is missing: model");
        assertThatThrownBy(() -> AgentDefinition.builder().model("any").build())
                .hasMessage("AgentDefinition is missing: name");
    }

    @Test
    void a_copy_from_the_builder_of_an_agent_equals_it_and_the_model_keeps_the_other_settings() {
        AgentDefinition tuned = LEAD.toBuilder().modelSettings(new ModelSettings("any", 0.2, 100, "low", Map.of()))
                .tools("bash").metadata("memory", Map.of("strategy", "full")).build();

        assertThat(tuned.toBuilder().build()).isEqualTo(tuned);
        assertThat(tuned.toBuilder().model("other").build().modelSettings())
                .isEqualTo(new ModelSettings("other", 0.2, 100, "low", Map.of()));
        assertThat(tuned.toBuilder().metadata("memory", null).build().metadata()).isEmpty();
    }
}

package ai.mindconnect.agent.capabilities.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;

class SkillToolResolverTest {

    private static final SkillDefinition CITATIONS = SkillDefinition.of("citations", "Use when citing sources.",
            "Cite as [n] and list the URLs at the end.");

    @Test
    void lists_every_skill_in_the_instructions_and_offers_the_tool_that_loads_one() {
        SkillToolResolver skills = new SkillToolResolver(SkillResolver.of(CITATIONS));

        assertThat(skills.instructions()).contains("## Skills").contains("- citations: Use when citing sources.");
        assertThat(skills.tools()).extracting(ToolDefinition::name).containsExactly(SkillToolResolver.TOOL);
        assertThat(skills.resolve(SkillToolResolver.TOOL).orElseThrow()
                .execute(new ToolCall("c1", SkillToolResolver.TOOL, Map.of("name", "citations"))))
                .isEqualTo(ToolOutput.ok("Cite as [n] and list the URLs at the end."));
    }

    @Test
    void a_skill_there_is_not_is_an_error_the_model_reads() {
        SkillToolResolver skills = new SkillToolResolver(SkillResolver.of(CITATIONS));

        assertThat(skills.resolve(SkillToolResolver.TOOL).orElseThrow()
                .execute(new ToolCall("c1", SkillToolResolver.TOOL, Map.of("name", "poetry"))))
                .isEqualTo(ToolOutput.failed("Error: there is no skill named poetry"));
    }

    @Test
    void without_a_skill_there_is_neither_the_tool_nor_a_line_in_the_instructions() {
        SkillToolResolver skills = new SkillToolResolver(SkillResolver.of());

        assertThat(skills.tools()).isEmpty();
        assertThat(skills.instructions()).isEmpty();
    }

    @Test
    void of_two_skills_of_the_same_name_the_resolver_named_first_wins() {
        SkillResolver project = SkillResolver.of(SkillDefinition.of("citations", "Project way.", "Cite inline."));
        SkillResolver merged = SkillResolver.firstOf(List.of(project, SkillResolver.of(CITATIONS)));

        assertThat(merged.all()).singleElement().extracting(SkillDefinition::instructions).isEqualTo("Cite inline.");
    }
}

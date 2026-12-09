package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class SkillDefinitionTest {

    @Test
    void a_skill_file_gives_name_description_tools_and_instructions() {
        SkillDefinition skill = SkillDefinition.fromMarkdown("ignored", """
                ---
                name: Weekly-Report
                description: Use when writing the weekly report
                tools: [file_read, grep]
                ---
                Read last week's report first.
                """, "/skills/weekly-report").orElseThrow();

        assertThat(skill).isEqualTo(new SkillDefinition("weekly-report", "Use when writing the weekly report",
                "Read last week's report first.", List.of("file_read", "grep"), "/skills/weekly-report", null));
    }

    @Test
    void an_empty_file_or_a_name_no_model_could_type_is_no_skill() {
        assertThat(SkillDefinition.fromMarkdown("empty", "---\nname: empty\n---\n", null)).isEmpty();
        assertThat(SkillDefinition.fromMarkdown("My Skill", "Do it.", null)).isEmpty();
    }

    @Test
    void loading_names_the_tools_and_the_directory_after_the_instructions() {
        SkillDefinition skill = new SkillDefinition("report", "", "Fill in template.md.", List.of("file_read"),
                "/skills/report", null);

        assertThat(skill.loadedInstructions()).isEqualTo("Fill in template.md.\n\n"
                + "This skill works with these tools: file_read.\n\n"
                + "The files this skill refers to are in /skills/report.");
    }
}

package ai.mindconnect.agent.capabilities.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;

/**
 * Skills read off disk: a directory with a {@code SKILL.md} and the files it
 * needs, or a lone {@code .md} for one that needs nothing.
 */
class DirectorySkillResolverTest {

    @TempDir
    Path dir;

    @Test
    void aDirectoryWithASkillFileIsASkillAndKnowsWhereItLives() throws Exception {
        Path skillDir = Files.createDirectories(dir.resolve("weekly-report"));
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                description: Use when writing the weekly report
                ---
                Start from template.md in this directory.
                """);
        Files.writeString(skillDir.resolve("template.md"), "# Week of …");

        var skills = new DirectorySkillResolver(dir).all();

        assertThat(skills).hasSize(1);
        assertThat(skills.get(0).name()).isEqualTo("weekly-report");
        assertThat(skills.get(0).description()).isEqualTo("Use when writing the weekly report");
        assertThat(skills.get(0).directory())
                .as("the model needs the path to open template.md")
                .isEqualTo(skillDir.toAbsolutePath().toString());
    }

    @Test
    void aLoneMarkdownFileIsASkillToo() throws Exception {
        Files.writeString(dir.resolve("release.md"), "Tag, then push the tag.");

        var skills = new DirectorySkillResolver(dir).all();

        assertThat(skills).singleElement().satisfies(skill -> {
            assertThat(skill.name()).isEqualTo("release");
            assertThat(skill.instructions()).isEqualTo("Tag, then push the tag.");
        });
    }

    @Test
    void whatIsNotASkillIsSkipped() throws Exception {
        Files.createDirectories(dir.resolve("no-skill-file"));
        Files.writeString(dir.resolve("notes.txt"), "not markdown");
        Files.writeString(dir.resolve("empty.md"), "---\nname: empty\n---\n");
        Files.writeString(dir.resolve("Not A Name.md"), "Body");
        Files.writeString(dir.resolve("good.md"), "Body");

        assertThat(new DirectorySkillResolver(dir).all()).extracting(SkillDefinition::name)
                .containsExactly("good");
    }

    @Test
    void aDirectoryThatIsNotThereYieldsNothing() {
        assertThat(new DirectorySkillResolver(dir.resolve("nope")).all()).isEmpty();
        assertThat(new DirectorySkillResolver(null).all()).isEmpty();
    }

    @Test
    void a_skill_written_after_the_resolver_was_made_is_found() throws Exception {
        DirectorySkillResolver resolver = new DirectorySkillResolver(dir);
        assertThat(resolver.all()).isEmpty();

        Files.writeString(dir.resolve("house-style.md"), "Short sentences. No exclamation marks.");

        assertThat(resolver.resolve("house-style")).isPresent();
    }
}

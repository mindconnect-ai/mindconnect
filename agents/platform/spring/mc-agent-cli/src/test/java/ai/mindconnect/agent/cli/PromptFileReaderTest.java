package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PromptFileReaderTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private void write(Path directory, String fileName, String content) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(fileName), content);
    }

    @Test
    void the_users_and_the_projects_files_are_commands_by_file_name_and_the_projects_wins() throws IOException {
        write(home.resolve("commands"), "review.md", "---\ndescription: Review a change\n---\nReview $ARGUMENTS.\n");
        write(home.resolve("commands"), "standup.md", "Write my standup.\n");
        write(home.resolve("commands"), "notes.txt", "not a prompt file");
        write(project.resolve(".mindconnect/commands"), "standup.md", "Write the team's standup.\n");

        assertThat(new PromptFileReader(home.resolve("commands")).read(Optional.of(project))).containsExactly(
                new PromptFile("/review", "Review a change", "Review $ARGUMENTS.\n"),
                new PromptFile("/standup", "send standup.md", "Write the team's standup.\n"));
    }

    @Test
    void without_the_directories_there_are_no_commands() {
        assertThat(new PromptFileReader(home.resolve("commands")).read(Optional.of(project))).isEmpty();
        assertThat(new PromptFileReader(home.resolve("commands")).read(Optional.empty())).isEmpty();
    }

    @Test
    void what_is_typed_after_the_name_takes_its_place_in_the_body_or_follows_it() {
        assertThat(new PromptFile("/review", "", "Review $ARGUMENTS for bugs.\n").message("the parser"))
                .isEqualTo("Review the parser for bugs.");
        assertThat(new PromptFile("/standup", "", "Write my standup.\n").message("")).isEqualTo("Write my standup.");
        assertThat(new PromptFile("/standup", "", "Write my standup.\n").message("in German"))
                .isEqualTo("Write my standup.\n\nin German");
    }
}

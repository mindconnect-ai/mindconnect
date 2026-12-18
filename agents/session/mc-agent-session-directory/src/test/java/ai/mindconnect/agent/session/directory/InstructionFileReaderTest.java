package ai.mindconnect.agent.session.directory;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The user's instruction directory: the same per-user directory the home and the skills use. */
class InstructionFileReaderTest {

    @TempDir
    Path root;

    @Test
    void an_email_id_finds_its_file_in_the_directory_its_home_uses() throws IOException {
        String id = "alice@example.com";
        Path home = Files.createDirectories(root.resolve(UserPath.pathSafe(id)));
        Files.writeString(home.resolve("AGENTS.md"), "Answer in German.");

        InstructionFileReader reader = InstructionFileReader.of(root + "/{user}");

        assertThat(reader.userDir(id)).isEqualTo(home);
        assertThat(reader.userSection(id)).contains("Answer in German.");
    }

    @Test
    void an_id_spelled_like_another_users_directory_does_not_reach_that_users_file() throws IOException {
        Path alices = Files.createDirectories(root.resolve(UserPath.pathSafe("alice@example.com")));
        Files.writeString(alices.resolve("AGENTS.md"), "Alice's own instructions.");
        String crafted = alices.getFileName().toString();

        InstructionFileReader reader = InstructionFileReader.of(root + "/{user}");

        assertThat(reader.userDir(crafted)).isNotEqualTo(alices);
        assertThat(reader.userSection(crafted)).isEmpty();
    }

    @Test
    void an_id_with_separators_or_dots_stays_one_directory_under_the_template() {
        InstructionFileReader reader = InstructionFileReader.of(root + "/{user}");

        for (String id : new String[] {"../bob", "a/b", "a\\b", "..", "."}) {
            Path dir = reader.userDir(id);
            assertThat(dir).as(id).isNotNull();
            assertThat(dir.getParent()).as(id).isEqualTo(root);
        }
    }

    @Test
    void a_template_with_a_tilde_is_under_the_accounts_home() {
        InstructionFileReader reader = InstructionFileReader.of("~/users/{user}");

        assertThat(reader.userDir("bob"))
                .isEqualTo(Path.of(System.getProperty("user.home"), "users", "bob"));
    }

    @Test
    void a_template_with_a_placeholder_and_no_user_has_no_directory() {
        InstructionFileReader reader = InstructionFileReader.of(root + "/{user}");

        assertThat(reader.userDir(null)).isNull();
        assertThat(reader.userDir(" ")).isNull();
    }
}

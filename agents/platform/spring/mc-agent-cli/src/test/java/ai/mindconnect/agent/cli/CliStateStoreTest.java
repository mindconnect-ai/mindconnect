package ai.mindconnect.agent.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The state lives in the mindconnect home; a save replaces it under its own name with nothing
 * left beside it, and the file an earlier version kept in the user's home is read until then.
 */
class CliStateStoreTest {

    @TempDir
    Path temp;

    private String previousUserHome;

    @BeforeEach
    void userHomeInTemp() {
        previousUserHome = System.getProperty("user.home");
        System.setProperty("user.home", temp.toString());
    }

    @AfterEach
    void userHomeBack() {
        System.setProperty("user.home", previousUserHome);
    }

    @Test
    void a_state_written_before_is_read_and_replaced_under_its_name() throws Exception {
        Path home = temp.resolve("mc-home");
        Files.createDirectories(home);
        Files.writeString(home.resolve("cli-state.json"), """
                {"view":"SESSION_LIST","lastAgentId":"helper","lastSessionId":null}""");
        CliStateStore store = new CliStateStore(new ObjectMapper(), home.toString());

        assertThat(store.load()).isEqualTo(CliState.sessionList("helper"));

        store.save(CliState.activeSession("helper", "s1"));

        assertThat(store.load()).isEqualTo(CliState.activeSession("helper", "s1"));
        try (Stream<Path> files = Files.list(home)) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("cli-state.json");
        }
    }

    @Test
    void the_state_an_earlier_version_left_is_read_until_the_new_file_exists() throws Exception {
        Path home = temp.resolve("mc-home");
        Path legacy = temp.resolve(".mindconnect-cli/state.json");
        Files.createDirectories(legacy.getParent());
        Files.writeString(legacy, """
                {"view":"SESSION_LIST","lastAgentId":"helper","lastSessionId":null}""");
        CliStateStore store = new CliStateStore(new ObjectMapper(), home.toString());

        assertThat(store.load()).isEqualTo(CliState.sessionList("helper"));

        store.save(CliState.activeSession("helper", "s1"));

        assertThat(home.resolve("cli-state.json")).exists();
        assertThat(store.load()).isEqualTo(CliState.activeSession("helper", "s1"));
    }
}

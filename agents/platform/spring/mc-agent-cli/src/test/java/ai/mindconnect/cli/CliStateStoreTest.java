package ai.mindconnect.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The state an earlier run left is read, and a save replaces it under its own name with nothing left beside it. */
class CliStateStoreTest {

    @TempDir
    Path home;

    @Test
    void a_state_written_before_is_read_and_replaced_under_its_name() throws Exception {
        Path file = home.resolve(".mindconnect-cli/state.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"view":"SESSION_LIST","lastAgentId":"helper","lastSessionId":null}""");
        String previousHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            CliStateStore store = new CliStateStore(new ObjectMapper());

            assertThat(store.load()).isEqualTo(CliState.sessionList("helper"));

            store.save(CliState.activeSession("helper", "s1"));

            assertThat(store.load()).isEqualTo(CliState.activeSession("helper", "s1"));
            try (Stream<Path> files = Files.list(file.getParent())) {
                assertThat(files.map(f -> f.getFileName().toString())).containsExactly("state.json");
            }
        } finally {
            System.setProperty("user.home", previousHome);
        }
    }
}

package ai.mindconnect.agent.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** One line about the data an earlier CLI left in ./data, and only when there is some and it is not in use. */
class OldDataNoticeTest {

    @TempDir
    Path started;
    @TempDir
    Path home;

    @Test
    void data_an_earlier_cli_wrote_is_named_with_the_properties_that_point_at_it() throws IOException {
        Files.createDirectories(started.resolve("data/local/sessions"));

        assertThat(OldDataNotice.of(started, home.resolve("data"))).hasValueSatisfying(line -> assertThat(line)
                .contains(started.resolve("data").toString(), "--mindconnect.data.base-dir=", "--mindconnect.user.id=mcuser")
                .doesNotContain("\n"));
        assertThat(Files.isDirectory(started.resolve("data/local/sessions"))).isTrue();
    }

    @Test
    void nothing_is_said_without_old_data_for_another_data_directory_or_when_it_is_the_one_in_use() throws IOException {
        assertThat(OldDataNotice.of(started, home.resolve("data"))).isEmpty();
        Files.createDirectories(started.resolve("data/fixtures"));
        assertThat(OldDataNotice.of(started, home.resolve("data"))).isEmpty();
        Files.createDirectories(started.resolve("data/system"));
        assertThat(OldDataNotice.of(started, started.resolve("data"))).isEmpty();
    }
}

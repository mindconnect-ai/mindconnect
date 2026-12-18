package ai.mindconnect.initialdata;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FileCopyInitialDataInstallerTest {

    @Test
    void a_new_entry_is_copied_under_its_file_name(@TempDir Path target) throws IOException {
        List<String> installed = new FileCopyInitialDataInstaller(target).install(List.of(entry("hello.json", "{}")));

        assertThat(installed).containsExactly("hello");
        assertThat(Files.readString(target.resolve("hello.json"))).isEqualTo("{}");
    }

    @Test
    void an_existing_file_is_kept_as_the_user_left_it(@TempDir Path target) throws IOException {
        Files.writeString(target.resolve("hello.yaml"), "mine");

        List<String> installed = new FileCopyInitialDataInstaller(target).install(List.of(entry("hello.json", "{}")));

        assertThat(installed).isEmpty();
        assertThat(target.resolve("hello.json")).doesNotExist();
        assertThat(Files.readString(target.resolve("hello.yaml"))).isEqualTo("mine");
    }

    @Test
    void an_entry_that_cannot_be_read_does_not_stop_the_others(@TempDir Path target) throws IOException {
        InitialData broken = new InitialData("broken.json", () -> {
            throw new IOException("unreadable");
        });

        List<String> installed = new FileCopyInitialDataInstaller(target)
                .install(List.of(broken, entry("hello.json", "{}")));

        assertThat(installed).containsExactly("hello");
        assertThat(target.resolve("broken.json")).doesNotExist();
    }

    @Test
    void the_files_of_a_directory_are_entries_in_name_order(@TempDir Path source, @TempDir Path target)
            throws IOException {
        Files.writeString(source.resolve("b.json"), "b");
        Files.writeString(source.resolve("a.json"), "a");
        Files.createDirectory(source.resolve("folder"));

        List<String> installed = new FileCopyInitialDataInstaller(target).install(InitialData.fromDirectory(source));

        assertThat(installed).containsExactly("a", "b");
        assertThat(Files.readString(target.resolve("b.json"))).isEqualTo("b");
    }

    @Test
    void a_directory_that_does_not_exist_has_no_entries(@TempDir Path source) {
        assertThat(InitialData.fromDirectory(source.resolve("missing"))).isEmpty();
    }

    private static InitialData entry(String name, String content) {
        return new InitialData(name, () -> new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }
}

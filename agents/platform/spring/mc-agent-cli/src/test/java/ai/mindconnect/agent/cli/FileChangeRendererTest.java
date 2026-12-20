package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileChangeRendererTest {

    @TempDir
    Path dir;

    private String shown(String tool, Map<String, Object> arguments) {
        return new FileChangeRenderer(dir).render(tool, arguments).orElseThrow().replaceAll("\033\\[\\d+m", "");
    }

    @Test
    void an_edit_shows_the_changed_line_in_the_file_around_it() throws IOException {
        Files.writeString(dir.resolve("a.txt"), "one\ntwo\nthree\n");

        assertThat(shown("file_edit", Map.of("path", "a.txt", "old_string", "two", "new_string", "TWO")))
                .isEqualTo("  a.txt\n  @@ -1,3 +1,3 @@\n   one\n  -two\n  +TWO\n   three");
    }

    @Test
    void a_write_of_a_new_file_shows_all_of_it_added() {
        assertThat(shown("file_write", Map.of("file_path", "new.txt", "content", "hi\n")))
                .isEqualTo("  new.txt (new file)\n  @@ -1,0 +1,1 @@\n  +hi");
    }

    @Test
    void a_write_over_a_file_shows_what_differs_from_it() throws IOException {
        Files.writeString(dir.resolve("a.txt"), "one\r\ntwo\r\n");

        assertThat(shown("file_write", Map.of("path", dir.resolve("a.txt").toString(), "content", "one\nzwei\n")))
                .isEqualTo("  a.txt\n  @@ -1,2 +1,2 @@\n   one\n  -two\n  +zwei");
    }

    @Test
    void a_passage_not_in_the_file_as_written_is_shown_on_its_own() throws IOException {
        Files.writeString(dir.resolve("a.txt"), "    indented\n");

        assertThat(shown("file_edit", Map.of("path", "a.txt", "old_string", "\tindented", "new_string", "\tmoved")))
                .startsWith("  a.txt (the passage as the call gives it)").contains("-\tindented", "+\tmoved");
    }

    @Test
    void another_tool_is_not_shown_as_a_change() {
        assertThat(new FileChangeRenderer(dir).render("bash", Map.of("command", "ls"))).isEmpty();
    }
}

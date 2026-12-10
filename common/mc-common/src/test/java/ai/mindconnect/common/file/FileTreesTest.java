package ai.mindconnect.common.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileTreesTest {

    @TempDir
    Path dir;

    @Test
    void deletes_a_directory_with_everything_below_it() throws Exception {
        Path root = dir.resolve("root");
        Files.createDirectories(root.resolve("a/b"));
        Files.writeString(root.resolve("a/b/file.txt"), "x");
        Files.writeString(root.resolve("top.txt"), "y");

        FileTrees.deleteRecursively(root);

        assertThat(root).doesNotExist();
        assertThat(dir).exists();
    }

    @Test
    void deletes_a_single_file() throws Exception {
        Path file = Files.writeString(dir.resolve("file.txt"), "x");

        FileTrees.deleteRecursively(file);

        assertThat(file).doesNotExist();
    }

    @Test
    void a_missing_path_is_no_error() throws Exception {
        FileTrees.deleteRecursively(dir.resolve("missing"));

        assertThat(dir).exists();
    }

    @Test
    void a_link_inside_is_removed_but_its_target_stays() throws Exception {
        Path outside = Files.createDirectories(dir.resolve("outside"));
        Path kept = Files.writeString(outside.resolve("kept.txt"), "x");
        Path root = Files.createDirectories(dir.resolve("root"));
        Files.createSymbolicLink(root.resolve("link"), outside);

        FileTrees.deleteRecursively(root);

        assertThat(root).doesNotExist();
        assertThat(kept).exists();
    }
}

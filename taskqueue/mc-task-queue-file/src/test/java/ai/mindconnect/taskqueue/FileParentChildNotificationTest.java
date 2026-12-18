package ai.mindconnect.taskqueue;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.file.FileTaskStore;

import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The contract of {@link ParentChildNotificationTest} on files: every store a directory of its own. */
class FileParentChildNotificationTest extends ParentChildNotificationTest {

    @TempDir
    static Path root;

    @Override
    TaskStore newStore() {
        try {
            return new FileTaskStore(Files.createTempDirectory(root, "tasks"), new JsonMapperFactory(List.of()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

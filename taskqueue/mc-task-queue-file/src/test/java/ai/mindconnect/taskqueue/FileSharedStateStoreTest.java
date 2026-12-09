package ai.mindconnect.taskqueue;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.file.FileSharedStateStore;

import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The contract of {@link SharedStateStoreTest} on files: every store a directory of its own. */
class FileSharedStateStoreTest extends SharedStateStoreTest {

    @TempDir
    static Path root;

    @Override
    SharedStateStore newStore() {
        try {
            return new FileSharedStateStore(Files.createTempDirectory(root, "shared-state"), new JsonMapperFactory(List.of()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

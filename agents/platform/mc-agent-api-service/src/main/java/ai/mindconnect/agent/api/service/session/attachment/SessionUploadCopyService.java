package ai.mindconnect.agent.api.service.session.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * The copy of an attached file in the session's uploads directory, where the file tools open it by path. A session
 * without a directory of its own ({@link UserHome#none}) gets no copy.
 */
final class SessionUploadCopyService {

    private static final Logger log = LoggerFactory.getLogger(SessionUploadCopyService.class);

    private final FileStore fileStore;
    private final ManagementRuntime runtime;

    SessionUploadCopyService(FileStore fileStore, ManagementRuntime runtime) {
        this.fileStore = fileStore;
        this.runtime = runtime;
    }

    /** Puts the stored file next to the session's other uploads; empty when the session has no directory. */
    Optional<Path> copy(ManagedSession session, StoredFile stored) throws IOException {
        Optional<Path> target = uploadsDir(session).map(dir -> dir.resolve(stored.name()));
        if (target.isPresent()) {
            try (InputStream content = fileStore.content(stored.id())) {
                Files.copy(content, target.get(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target;
    }

    boolean exists(ManagedSession session, String fileName) {
        return uploadsDir(session).map(dir -> Files.exists(dir.resolve(fileName))).orElse(false);
    }

    /** Takes away the copy a failed attach put down. */
    void discard(Optional<Path> copy) {
        copy.ifPresent(path -> {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                log.warn("Removing the copy {} of a failed attach failed: {}", path, e.getMessage());
            }
        });
    }

    /** The copy of a detached file; a stale one left behind would be harmless. */
    void delete(ManagedSession session, String fileName) {
        uploadsDir(session).ifPresent(dir -> {
            try {
                Files.deleteIfExists(dir.resolve(fileName));
            } catch (IOException ignored) {
                // The record and the entry are gone; a stale copy is harmless.
            }
        });
    }

    private Optional<Path> uploadsDir(ManagedSession session) {
        return userHome().uploadsDirOf(session.userId().value(), session.id().value());
    }

    /** Unconfigured means no directory of the session's own. */
    private UserHome userHome() {
        return runtime.find(UserHome.class).orElseGet(UserHome::none);
    }
}

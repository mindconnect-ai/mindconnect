package ai.mindconnect.agent.api.service.session.attachment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * Records an attached file on its session and, when its copy landed in the session's own directory, that directory as
 * an additional one: the system prompt names the copy's path, so the file tools must be allowed to open it.
 */
final class AttachmentRecordingService {

    private final ManagementRuntime runtime;

    AttachmentRecordingService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /**
     * @param ownDirectory the session's own directory, where the file's copy lies; empty without a copy
     * @return false when the session is gone
     */
    boolean record(ManagedSessionHandle handle, SessionAttachment attached, Optional<Path> ownDirectory) {
        try {
            ManagedSession session = handle.attachFile(attached);
            SessionDirectories directories = session.directories();
            ownDirectory.filter(dir -> !reaches(directories, dir))
                    .ifPresent(dir -> {
                        List<Path> additional = new ArrayList<>(directories.additionalDirectories());
                        additional.add(dir);
                        runtime.in(handle.scope()).sessionManagement().changeDirectories(session.id(),
                                directories.withAdditionalDirectories(additional));
                    });
            return true;
        } catch (IllegalArgumentException unknownSession) {
            return false;
        }
    }

    /** Is the directory the working one or an additional one, or inside one of them? */
    private static boolean reaches(SessionDirectories directories, Path dir) {
        return directories.workingDirectory().filter(dir::startsWith).isPresent()
                || directories.additionalDirectories().stream().anyMatch(dir::startsWith);
    }
}

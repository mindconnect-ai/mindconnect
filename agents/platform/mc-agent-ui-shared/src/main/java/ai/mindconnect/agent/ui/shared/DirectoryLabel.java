package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;

import java.nio.file.Path;

/**
 * Shared by chat and admin UI: how a folder is named on screen, the chat's own session directory
 * as "Session dir" instead of its session id.
 */
public final class DirectoryLabel {

    public static final String SESSION_DIR = "Session dir";

    private DirectoryLabel() {}

    public static String label(String dir, SessionId sessionId) {
        String folderName = lastPathSegment(dir);
        return sessionId != null && folderName.equals(sessionId.value()) ? SESSION_DIR : folderName;
    }

    static String lastPathSegment(String dir) {
        Path file = Path.of(dir).getFileName();
        return file == null ? dir : file.toString();
    }
}

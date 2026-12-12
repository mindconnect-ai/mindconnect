package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;

import java.nio.file.Path;

/** How a folder is named on screen: by its own name, the chat's own directory not by its session id. */
public final class DirectoryLabel {

    public static final String SESSION_DIR = "Session dir";

    private DirectoryLabel() {}

    /** The folder's own name, except the chat's own directory, which would show the session id. */
    public static String label(String dir, SessionId sessionId) {
        String name = name(dir);
        return sessionId != null && name.equals(sessionId.value()) ? SESSION_DIR : name;
    }

    /** The last segment of a path — the folder's own name; the path itself at a root. */
    static String name(String dir) {
        Path file = Path.of(dir).getFileName();
        return file == null ? dir : file.toString();
    }
}

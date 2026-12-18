package ai.mindconnect.agent.tools.code;

import java.nio.file.Path;

/**
 * A directory of the host machine made visible inside the code-execution
 * container, at {@link #MOUNT_POINT}.
 *
 * <p>A deliberate hole in the container's isolation, so the directory comes from
 * the operator, never from a tool argument: a path chosen by model output will
 * eventually be {@code /} or {@code ~/.ssh}. Read-only unless someone opts out.
 */
public record HostMount(Path dir, boolean readOnly) {

    /** Where the host directory appears inside the container. */
    public static final String MOUNT_POINT = "/mnt/host";

    public HostMount {
        if (dir == null) {
            throw new IllegalArgumentException("HostMount.dir must not be null");
        }
    }

    /** Part of the container key: the mount is fixed at container start. */
    public static String key(HostMount mount) {
        return mount == null ? "-" : mount.dir().toAbsolutePath() + (mount.readOnly() ? ":ro" : ":rw");
    }

    /** For the log line and the tool description. */
    public String describe() {
        return dir + " → " + MOUNT_POINT + (readOnly ? " (read-only)" : " (writable)");
    }
}

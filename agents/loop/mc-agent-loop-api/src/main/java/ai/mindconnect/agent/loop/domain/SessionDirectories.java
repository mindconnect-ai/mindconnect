package ai.mindconnect.agent.loop.domain;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Where a session's tools work. Here and not in the session level because a
 * tool's call scope carries it too, and the tools do not see the session level.
 *
 * @param workingDirectory      the directory the session is "in": a file tool's base, where a project's
 *                              instructions, skills and agents are read from; empty for a session that has none
 * @param additionalDirectories further directories its tools may reach by absolute path
 */
public record SessionDirectories(Optional<Path> workingDirectory, List<Path> additionalDirectories) {

    public static final SessionDirectories NONE = new SessionDirectories(Optional.empty(), List.of());

    public SessionDirectories {
        additionalDirectories = List.copyOf(additionalDirectories);
    }

    /** Working in {@code workingDirectory}, with no further directories. */
    public static SessionDirectories of(Path workingDirectory) {
        return new SessionDirectories(Optional.of(workingDirectory), List.of());
    }

    public SessionDirectories withWorkingDirectory(Optional<Path> changed) {
        return new SessionDirectories(changed, additionalDirectories);
    }

    public SessionDirectories withAdditionalDirectories(List<Path> changed) {
        return new SessionDirectories(workingDirectory, changed);
    }
}

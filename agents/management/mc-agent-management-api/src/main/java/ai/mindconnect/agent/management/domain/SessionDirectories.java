package ai.mindconnect.agent.management.domain;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Where a session's tools work.
 *
 * @param working    the directory tools start from; empty for a session that has none
 * @param additional further directories its tools may reach
 */
public record SessionDirectories(Optional<Path> working, List<Path> additional) {

    public static final SessionDirectories NONE = new SessionDirectories(Optional.empty(), List.of());

    public SessionDirectories {
        additional = List.copyOf(additional);
    }

    public SessionDirectories withWorking(Optional<Path> changed) {
        return new SessionDirectories(changed, additional);
    }

    public SessionDirectories withAdditional(List<Path> changed) {
        return new SessionDirectories(working, changed);
    }
}

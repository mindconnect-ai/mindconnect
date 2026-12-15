package ai.mindconnect.agent.api.service.session;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The directories a session is to work in, as a client asks for them.
 *
 * @param workingDirectory      null or blank clears it
 * @param additionalDirectories absent keeps the session's current ones, empty clears them; null and blank entries
 *                              are left out
 */
public record ChangeDirectoriesRequest(String workingDirectory, List<String> additionalDirectories) {

    Optional<Path> workingDirectoryPath() {
        return Optional.ofNullable(workingDirectory).filter(path -> !path.isBlank()).map(Path::of);
    }

    Optional<List<Path>> additionalDirectoryPaths() {
        return Optional.ofNullable(additionalDirectories).map(paths -> paths.stream().filter(Objects::nonNull)
                .filter(path -> !path.isBlank()).map(Path::of).toList());
    }
}

package ai.mindconnect.agent.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The line that tells a user with CLI data in {@code ./data} where the CLI's data is
 * ({@code ~/.mindconnect/data}, shared with the {@code mc} command). That data is never moved,
 * merged or deleted; whoever wants it points the CLI at it.
 */
final class OldDataNotice {

    private OldDataNotice() {
    }

    /**
     * The notice, when {@code workingDirectory} holds data the old CLI wrote and the CLI now works on
     * another directory; empty otherwise. A {@code data} directory without the namespace or system
     * folder the runtime writes is somebody else's and not mentioned.
     */
    static Optional<String> of(Path workingDirectory, Path dataDirectory) {
        Path old = workingDirectory.resolve("data").toAbsolutePath().normalize();
        boolean written = Files.isDirectory(old.resolve("local")) || Files.isDirectory(old.resolve("system"));
        if (!written || old.equals(dataDirectory.toAbsolutePath().normalize())) {
            return Optional.empty();
        }
        return Optional.of("Data of an earlier CLI is in " + old + " (user mcuser); this CLI works on "
                + dataDirectory.toAbsolutePath().normalize() + ". To use the old data, start it with "
                + "--mindconnect.data.base-dir=" + old + " --mindconnect.user.id=mcuser");
    }
}

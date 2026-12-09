package ai.mindconnect.arch;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The root of the repository, found by walking up from where a test runs to
 * the directory that holds {@code mc-java-parent}. The dependency checks read
 * POMs and sources of several areas; a fixed number of {@code ..} would break
 * the day an arch-tests module sits one level deeper.
 */
public final class RepositoryRoot {

    private static final String MARKER = "mc-java-parent/pom.xml";

    private RepositoryRoot() {
    }

    /** The root above the working directory; fails where there is none rather than check an empty tree. */
    public static Path find() {
        Path start = Path.of("").toAbsolutePath();
        for (Path candidate = start; candidate != null; candidate = candidate.getParent()) {
            if (Files.isRegularFile(candidate.resolve(MARKER))) {
                return candidate;
            }
        }
        throw new IllegalStateException("No repository root (a directory with " + MARKER + ") above " + start);
    }
}

package ai.mindconnect.agent.management.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;

/**
 * The directories a user may pick a working directory from — what a picker
 * in the chat shows. Browses the same tree the {@link WorkingDirPolicy}
 * allows and nothing beyond it: the listing starts at the policy's root
 * (the user's own, on a per-user root) and every step down is validated
 * like a {@code /cd}. An unrestricted policy — the CLI — starts at the
 * user's home.
 *
 * <p>Only directories, none of them hidden, sorted by name, at most
 * {@link WorkingDirectoryListing#MAX_ENTRIES} of them; a bigger directory is cut and says so.
 */
public final class WorkingDirBrowser {

    private final WorkingDirPolicy policy;

    public WorkingDirBrowser(WorkingDirPolicy policy) {
        this.policy = policy == null ? WorkingDirPolicy.unrestricted() : policy;
    }

    /**
     * Creates {@code name} inside {@code parent} — the directory shown, or
     * the root when {@code parent} is {@code null} — and answers the new
     * directory. The parent is validated like any working directory, so
     * nothing is created outside the policy's tree; the name is one plain
     * segment: no separators, not {@code .} or {@code ..}, not hidden.
     */
    public Path create(String userId, String parent, String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A folder needs a name");
        }
        String n = name.trim();
        if (n.contains("/") || n.contains("\\") || n.equals(".") || n.equals("..") || n.startsWith(".")) {
            throw new IllegalArgumentException("Not a folder name: " + n
                    + " — one plain name, no slashes, not starting with a dot");
        }
        policy.requireChoice();
        WorkingDirPolicy user = policy.forUser(userId);
        Path root = user.realRoot();
        String base = parent == null || parent.isBlank()
                ? (root != null ? root : Path.of(System.getProperty("user.home"))).toString()
                : user.validate(parent);
        Path dir = Path.of(base).resolve(n);
        if (Files.exists(dir)) {
            if (Files.isDirectory(dir)) return dir;
            throw new IllegalArgumentException("A file of that name is already there: " + dir);
        }
        try {
            Files.createDirectory(dir);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot create " + dir + ": " + e.getMessage());
        }
        return dir;
    }

    /**
     * The sub-directories of {@code path} for {@code userId} — of the root
     * when {@code path} is {@code null} or blank. An
     * {@link IllegalArgumentException} names a path that is no directory or
     * lies outside the root.
     */
    public WorkingDirectoryListing list(String userId, String path) {
        policy.requireChoice();
        WorkingDirPolicy user = policy.forUser(userId);
        // The real root: validate() answers real paths, and the way up is found by comparing against it.
        Path root = user.realRoot();
        Path start = root != null ? root : Path.of(System.getProperty("user.home"));
        String current = path == null || path.isBlank() ? start.toString() : user.validate(path);
        Path dir = Path.of(current);
        Path parent = dir.getParent();
        String parentOrNull = parent == null || (root != null && !dir.startsWith(root)) || dir.equals(root)
                ? null : parent.toString();

        List<String> subdirs = new ArrayList<>();
        boolean truncated = false;
        try (Stream<Path> entries = Files.list(dir)) {
            List<Path> dirs = entries
                    .filter(p -> Files.isDirectory(p) && !p.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT)))
                    .toList();
            for (Path d : dirs) {
                if (subdirs.size() >= WorkingDirectoryListing.MAX_ENTRIES) {
                    truncated = true;
                    break;
                }
                subdirs.add(d.toString());
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot list " + dir + ": " + e.getMessage());
        }
        return new WorkingDirectoryListing(root == null ? null : root.toString(), current, parentOrNull, List.copyOf(subdirs), truncated);
    }

    public Path create(ai.mindconnect.agent.UserId userId, String parent, String name) {
        return create(userId == null ? null : userId.value(), parent, name);
    }

    public WorkingDirectoryListing list(ai.mindconnect.agent.UserId userId, String path) {
        return list(userId == null ? null : userId.value(), path);
    }
}

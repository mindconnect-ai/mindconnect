package ai.mindconnect.workflow.admin.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** Workflow admin UI: the directory tree the run form's file chooser browses; a path that leaves the base directory lands back at the base. */
final class RunFileBrowser {

    private final Path base;

    RunFileBrowser(Path base) {
        this.base = base.toAbsolutePath().normalize();
    }

    Path base() {
        return base;
    }

    Path resolveDirectory(String dir) {
        Path resolved = resolveDirectoryOrFile(dir);
        return Files.isDirectory(resolved) ? resolved : base;
    }

    Path resolveDirectoryOrFile(String rel) {
        if (rel == null || rel.isBlank()) {
            return base;
        }
        Path resolved = base.resolve(rel).normalize();
        return resolved.startsWith(base) ? resolved : base;
    }

    String relativize(Path path) {
        return base.relativize(path.toAbsolutePath().normalize()).toString();
    }

    List<Path> visibleEntriesDirectoriesFirst(Path directory) throws IOException {
        try (var stream = Files.list(directory)) {
            return stream.filter(p -> !p.getFileName().toString().startsWith("."))
                    .sorted(Comparator
                            .comparing((Path p) -> !Files.isDirectory(p))
                            .thenComparing(p -> p.getFileName().toString().toLowerCase()))
                    .toList();
        }
    }
}

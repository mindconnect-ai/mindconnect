package ai.mindconnect.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The files below a directory of modules, build output left out: {@code target}
 * of Maven, {@code bin} of an IDE, {@code node_modules} and hidden directories
 * hold copies and downloads, never a module of the repository, and reading them
 * would report what nobody wrote.
 */
final class ModuleFileScanner {

    private static final Set<String> BUILD_OUTPUT = Set.of("target", "bin", "node_modules");

    private ModuleFileScanner() {
    }

    /** The files below {@code directory} that {@code wanted} accepts, sorted; {@code skipped} subtrees are not entered. */
    static List<Path> find(Path directory, Predicate<Path> skipped, Predicate<Path> wanted) {
        List<Path> found = new ArrayList<>();
        if (!Files.isDirectory(directory)) {
            return found;
        }
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                    String name = dir.getFileName().toString();
                    boolean output = !dir.equals(directory) && (BUILD_OUTPUT.contains(name) || name.startsWith("."));
                    return output || skipped.test(dir) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (wanted.test(file)) {
                        found.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the modules under " + directory, e);
        }
        found.sort(null);
        return found;
    }
}

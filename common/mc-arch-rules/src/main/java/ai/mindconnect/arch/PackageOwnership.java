package ai.mindconnect.arch;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;

import java.io.File;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The Java packages that only the modules under one directory define, as a
 * predicate on classes. An area that must know nothing of another cannot tell
 * a foreign class by its module: its arch tests import only its own modules,
 * so a class of the other area has no location, only a package. Read off the
 * main source trees, a package added there is covered without touching a
 * rule; a package that a module elsewhere defines too is not the directory's
 * alone and does not count.
 */
public final class PackageOwnership {

    private static final String MAIN_SOURCES = "/src/main/java/";

    private PackageOwnership() {
    }

    /** Classes in a package that the main sources under {@code directory}, relative to {@code root}, alone define. */
    public static DescribedPredicate<JavaClass> definedOnlyUnder(Path root, String directory) {
        Path owner = root.resolve(directory).normalize();
        Set<String> own = packageUnder(owner, dir -> false);
        if (own.isEmpty()) {
            throw new IllegalStateException("No main sources under " + owner);
        }
        own.removeAll(packageUnder(root, dir -> dir.normalize().equals(owner)));
        Set<String> exclusive = Set.copyOf(own);
        return DescribedPredicate.describe("reside in a package only modules under " + directory + "/ define",
                javaClass -> exclusive.contains(javaClass.getPackageName()));
    }

    private static Set<String> packageUnder(Path directory, Predicate<Path> skipped) {
        return ModuleFileScanner.find(directory, skipped, file -> file.toString().endsWith(".java")).stream()
                .map(file -> file.toString().replace(File.separatorChar, '/'))
                .filter(file -> file.contains(MAIN_SOURCES))
                .map(file -> file.substring(file.lastIndexOf(MAIN_SOURCES) + MAIN_SOURCES.length(), file.lastIndexOf('/') + 1))
                .map(path -> path.isEmpty() ? "" : path.substring(0, path.length() - 1).replace('/', '.'))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}

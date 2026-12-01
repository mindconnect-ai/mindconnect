package ai.mindconnect.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The POM half of a dependency rule between module directories: no module
 * under one of the {@code dependent} directories names a module under one of
 * the {@code forbidden} directories as a dependency, in any scope, or as its
 * parent. ArchUnit sees only what the bytecode names, and the compiler copies a
 * constant into its user: a class that reads a foreign constant leaves no
 * trace in its class file, yet its module still needs the dependency to
 * compile. Read from the POMs, the dependency shows either way. A parent counts
 * because it hands down its managed versions, properties and plugins.
 *
 * <p>Directories are relative to {@code root}; every {@code pom.xml} below one
 * is a module, at any depth, build output aside. A module under both sets is a
 * dependent one, so that a directory can forbid the area around it, as the
 * vector store under {@code agents/} does. A directory without a module fails
 * the check: a vacuous pass must never look green.
 */
public record PomDependencyRule(Path root, Set<String> dependents, Set<String> forbidden) {

    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern DEPENDENCIES = Pattern.compile("(?s)<dependencies>(.*?)</dependencies>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>(.*?)</parent>");

    public PomDependencyRule {
        dependents = Set.copyOf(dependents);
        forbidden = Set.copyOf(forbidden);
    }

    /**
     * Each offence as {@code <pom> -> <artifactId>} or {@code <pom> -> parent <artifactId>},
     * the POM relative to the root, sorted by POM.
     */
    public List<String> offences() {
        List<Path> dependentPom = pomUnder(dependents);
        Set<String> dependentId = artifactIdOf(dependentPom);
        Set<String> forbiddenId = artifactIdOf(pomUnder(forbidden));
        forbiddenId.removeAll(dependentId);

        List<String> offence = new ArrayList<>();
        for (Path pom : dependentPom) {
            String text = read(pom);
            String where = root.relativize(pom).toString();
            parentOf(text).filter(forbiddenId::contains)
                    .ifPresent(parent -> offence.add(where + " -> parent " + parent));
            for (String dependency : dependencyOf(text)) {
                if (forbiddenId.contains(dependency)) {
                    offence.add(where + " -> " + dependency);
                }
            }
        }
        return offence;
    }

    private List<Path> pomUnder(Collection<String> directories) {
        List<Path> pom = new ArrayList<>();
        for (String each : directories.stream().sorted().toList()) {
            List<Path> found = ModuleFileScanner.find(root.resolve(each), dir -> dir.getFileName().toString().equals("src"),
                    file -> file.getFileName().toString().equals("pom.xml"));
            if (found.isEmpty()) {
                throw new IllegalStateException("No module under " + root.resolve(each));
            }
            pom.addAll(found);
        }
        return pom;
    }

    private static Set<String> artifactIdOf(List<Path> poms) {
        Set<String> id = new HashSet<>();
        for (Path each : poms) {
            id.add(ownArtifactId(each, read(each)));
        }
        return id;
    }

    /** The module's own id: the first artifactId outside the parent declaration. */
    private static String ownArtifactId(Path pom, String text) {
        Matcher id = ARTIFACT_ID.matcher(PARENT.matcher(text).replaceFirst(""));
        if (!id.find()) {
            throw new IllegalStateException("A POM without artifactId: " + pom);
        }
        return id.group(1);
    }

    private static Optional<String> parentOf(String text) {
        Matcher parent = PARENT.matcher(text);
        if (!parent.find()) {
            return Optional.empty();
        }
        Matcher id = ARTIFACT_ID.matcher(parent.group(1));
        return id.find() ? Optional.of(id.group(1)) : Optional.empty();
    }

    /** What the module depends on; managed versions, plugins and exclusions do not count. */
    private static List<String> dependencyOf(String text) {
        String used = text.replaceAll("(?s)<dependencyManagement>.*?</dependencyManagement>", "")
                .replaceAll("(?s)<build>.*?</build>", "")
                .replaceAll("(?s)<exclusions>.*?</exclusions>", "");
        Matcher block = DEPENDENCIES.matcher(used);
        List<String> dependency = new ArrayList<>();
        while (block.find()) {
            Matcher id = ARTIFACT_ID.matcher(block.group(1));
            while (id.find()) {
                dependency.add(id.group(1));
            }
        }
        return dependency;
    }

    private static String read(Path pom) {
        try {
            return Files.readString(pom);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + pom, e);
        }
    }
}

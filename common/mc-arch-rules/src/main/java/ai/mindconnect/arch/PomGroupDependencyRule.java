package ai.mindconnect.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The POM half of a rule against a foreign framework: no module under one of the {@code dependent}
 * directories, outside the {@code allowed} ones, declares a direct dependency whose groupId starts
 * with {@code groupPrefix}, in any scope but {@code test}. Where {@link PomDependencyRule} forbids
 * modules of this repository, this one forbids a family of foreign artifacts, such as everything
 * of {@code org.springframework}. Managed versions, plugins and exclusions do not count; a
 * dependency that reaches a module only through another one does not count either, since that
 * other module is checked by itself.
 *
 * <p>Directories are relative to {@code root}; every {@code pom.xml} below one is a module, at any
 * depth, build output aside. A directory without a module fails the check, so that a vacuous pass
 * never looks green.
 */
public record PomGroupDependencyRule(Path root, Set<String> dependents, Set<String> allowed, String groupPrefix) {

    private static final Pattern DEPENDENCY = Pattern.compile("(?s)<dependency>(.*?)</dependency>");
    private static final Pattern GROUP_ID = Pattern.compile("<groupId>\\s*([^<\\s]+)\\s*</groupId>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern SCOPE = Pattern.compile("<scope>\\s*([^<\\s]+)\\s*</scope>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>.*?</parent>");

    public PomGroupDependencyRule {
        dependents = Set.copyOf(dependents);
        allowed = Set.copyOf(allowed);
    }

    /** One forbidden dependency of a module. */
    private record Offence(String pom, String module, String dependency) {
    }

    /** Each offence as {@code <pom> -> <groupId>:<artifactId>}, the POM relative to the root, sorted by POM. */
    public List<String> offences() {
        return offence().stream().map(one -> one.pom() + " -> " + one.dependency()).toList();
    }

    /**
     * What breaks the rule given the known exceptions, by module artifact id with the reason as
     * value: every offence of a module that is not an exception, and every exception that no longer
     * declares such a dependency, since the list may only shrink. Empty when all holds.
     */
    public List<String> violations(Map<String, String> exception) {
        List<Offence> offence = offence();
        List<String> violation = new ArrayList<>();
        offence.stream().filter(one -> !exception.containsKey(one.module()))
                .forEach(one -> violation.add(one.pom() + " -> " + one.dependency()));
        Set<String> offending = new TreeSet<>();
        offence.forEach(one -> offending.add(one.module()));
        new TreeSet<>(exception.keySet()).stream().filter(module -> !offending.contains(module))
                .forEach(module -> violation.add(module + ": listed as an exception but declares no "
                        + groupPrefix + " dependency any more — remove it from the list"));
        return violation;
    }

    private List<Offence> offence() {
        List<Path> allowedDirectory = allowed.stream().map(root::resolve).toList();
        List<Offence> offence = new ArrayList<>();
        for (String each : dependents.stream().sorted().toList()) {
            List<Path> pom = ModuleFileScanner.find(root.resolve(each), dir -> dir.getFileName().toString().equals("src"),
                    file -> file.getFileName().toString().equals("pom.xml"));
            if (pom.isEmpty()) {
                throw new IllegalStateException("No module under " + root.resolve(each));
            }
            for (Path module : pom.stream().sorted().toList()) {
                if (allowedDirectory.stream().anyMatch(module::startsWith)) {
                    continue;
                }
                String text = read(module);
                String artifactId = ownArtifactId(module, text);
                String where = root.relativize(module).toString();
                Matcher dependency = DEPENDENCY.matcher(used(text));
                while (dependency.find()) {
                    String declaration = dependency.group(1);
                    Matcher group = GROUP_ID.matcher(declaration);
                    Matcher id = ARTIFACT_ID.matcher(declaration);
                    Matcher scope = SCOPE.matcher(declaration);
                    boolean test = scope.find() && scope.group(1).equals("test");
                    if (!test && group.find() && group.group(1).startsWith(groupPrefix) && id.find()) {
                        offence.add(new Offence(where, artifactId, group.group(1) + ":" + id.group(1)));
                    }
                }
            }
        }
        return offence;
    }

    /** The POM without managed versions, plugins and exclusions: what the module itself depends on. */
    private static String used(String text) {
        return text.replaceAll("(?s)<dependencyManagement>.*?</dependencyManagement>", "")
                .replaceAll("(?s)<build>.*?</build>", "")
                .replaceAll("(?s)<exclusions>.*?</exclusions>", "");
    }

    private static String ownArtifactId(Path pom, String text) {
        Matcher id = ARTIFACT_ID.matcher(PARENT.matcher(text).replaceFirst(""));
        if (!id.find()) {
            throw new IllegalStateException("A POM without artifactId: " + pom);
        }
        return id.group(1);
    }

    private static String read(Path pom) {
        try {
            return Files.readString(pom);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + pom, e);
        }
    }
}

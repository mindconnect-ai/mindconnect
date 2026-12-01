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
 * The POM rule for optional dependencies: a dependency is declared {@code <optional>true</optional>}
 * only by a builder module (its artifact id ends in {@code -builder}), a starter (it contains
 * {@code -starter}) or an app (it ends in {@code -app}), or when it is a build-time tool —
 * {@code lombok}, {@code spring-boot-devtools}, {@code spring-boot-configuration-processor} —
 * which never reaches a user. A builder takes an adapter with foreign jars only when the program
 * adds it and says at once which artifact is missing, a starter or an app is the end of the line;
 * any library that leaves a dependency out of its users' class path hands them a
 * {@code NoClassDefFoundError} somewhere later. Every {@code pom.xml} below one of the directories
 * is a module, at any depth, build output aside; a directory without a module fails the check, so
 * that a vacuous pass never looks green.
 */
public record OptionalDependencyRule(Path root, Set<String> directories) {

    private static final Pattern DEPENDENCY = Pattern.compile("(?s)<dependency>(.*?)</dependency>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern OPTIONAL = Pattern.compile("<optional>\\s*true\\s*</optional>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>.*?</parent>");

    /** Tools of the build that never reach whoever uses the module. */
    private static final Set<String> BUILD_TOOL = Set.of("lombok", "spring-boot-devtools",
            "spring-boot-configuration-processor");

    public OptionalDependencyRule {
        directories = Set.copyOf(directories);
    }

    /** One optional dependency of a module that may not declare it. */
    private record Offence(String pom, String module, String dependency) {
    }

    /** Each offence as {@code <pom> -> <artifactId>}, the POM relative to the root, sorted by POM. */
    public List<String> offences() {
        return offence().stream().map(one -> one.pom() + " -> " + one.dependency()).toList();
    }

    /**
     * What breaks the rule given the area's known exceptions, by module artifact id with the reason
     * as value: every offence of a module that is not an exception, and every exception that no
     * longer declares an optional dependency, since the list may only shrink. Empty when all holds.
     */
    public List<String> violations(Map<String, String> exception) {
        List<Offence> offence = offence();
        List<String> violation = new ArrayList<>();
        offence.stream().filter(one -> !exception.containsKey(one.module()))
                .forEach(one -> violation.add(one.pom() + " -> " + one.dependency()
                        + ": optional outside a builder, starter or app"));
        Set<String> offending = new TreeSet<>();
        offence.forEach(one -> offending.add(one.module()));
        new TreeSet<>(exception.keySet()).stream().filter(module -> !offending.contains(module))
                .forEach(module -> violation.add(module + ": listed as an exception but declares no optional "
                        + "dependency any more — remove it from the list"));
        return violation;
    }

    private List<Offence> offence() {
        List<Offence> offence = new ArrayList<>();
        for (String each : directories.stream().sorted().toList()) {
            List<Path> pom = ModuleFileScanner.find(root.resolve(each), dir -> dir.getFileName().toString().equals("src"),
                    file -> file.getFileName().toString().equals("pom.xml"));
            if (pom.isEmpty()) {
                throw new IllegalStateException("No module under " + root.resolve(each));
            }
            for (Path module : pom.stream().sorted().toList()) {
                String text = read(module);
                String artifactId = ownArtifactId(module, text);
                if (mayDeclareOptional(artifactId)) {
                    continue;
                }
                String where = root.relativize(module).toString();
                Matcher dependency = DEPENDENCY.matcher(text);
                while (dependency.find()) {
                    Matcher id = ARTIFACT_ID.matcher(dependency.group(1));
                    if (OPTIONAL.matcher(dependency.group(1)).find() && id.find() && !BUILD_TOOL.contains(id.group(1))) {
                        offence.add(new Offence(where, artifactId, id.group(1)));
                    }
                }
            }
        }
        return offence;
    }

    private static boolean mayDeclareOptional(String artifactId) {
        return artifactId.endsWith("-builder") || artifactId.contains("-starter") || artifactId.endsWith("-app");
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

package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The BOM a program imports, mc-bom, manages exactly the modules of the release reactor that a
 * program may depend on, plus the mc-semantic-ui artifacts from their own repository, and each
 * entry bundle with type pom: a module added to the reactor and forgotten in the BOM would leave
 * its users to guess its version. Read from the POMs, since the BOM is a list kept by hand.
 */
class BomTest {

    private static final Pattern MODULE = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>");
    private static final Pattern DEPENDENCY = Pattern.compile("(?s)<dependency>(.*?)</dependency>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>.*?</parent>");
    private static final Pattern TYPE_POM = Pattern.compile("<type>\\s*pom\\s*</type>");
    private static final Pattern DEPENDENCY_MANAGEMENT =
            Pattern.compile("(?s)<dependencyManagement>(.*?)</dependencyManagement>");
    private static final Pattern OWN_GROUP = Pattern.compile("<groupId>\\s*ai\\.mindconnect\\s*</groupId>");

    /** Release-reactor modules that are not published for programs to depend on, by artifact id. */
    private static final Set<String> NOT_FOR_PROGRAMS = Set.of(
            "mc-java-parent", "mc-agents-parent", "mc-agent-quarkus-parent", "mc-workflow-parent", "mc-shell-parent", "mc-bom",
            "mc-arch-rules", "mc-agent-cli", "mc-agent-smoke-tests",
            "mc-agent-browser-tests", "mc-workflow-test");

    /**
     * The only artifacts mc-bom manages that this repository does not build: mc-semantic-ui, from
     * its own repository, so that a UI extension gets the version this release is built against.
     */
    private static final Set<String> FROM_SEMANTIC_UI = Set.of(
            "mc-semantic-ui-core", "mc-semantic-ui-ext-chart", "mc-semantic-ui-ext-diagram",
            "mc-semantic-ui-ext-json", "mc-semantic-ui-ext-markdown", "mc-semantic-ui-endpoint",
            "mc-semantic-ui-endpoint-spring", "mc-semantic-ui-endpoint-jdk", "mc-semantic-ui-endpoint-processor");

    private final Path root = RepositoryRoot.find();

    @Test
    void the_bom_manages_every_module_a_program_may_depend_on_and_nothing_else() {
        Set<String> expected = new TreeSet<>(FROM_SEMANTIC_UI);
        for (String module : moduleOf(read(root.resolve("pom.xml")))) {
            String artifactId = ownArtifactId(read(root.resolve(module).resolve("pom.xml")));
            if (isForPrograms(artifactId)) {
                expected.add(artifactId);
            }
        }
        Set<String> managed = new TreeSet<>();
        Matcher dependency = DEPENDENCY.matcher(read(root.resolve("mc-bom/pom.xml")));
        while (dependency.find()) {
            Matcher id = ARTIFACT_ID.matcher(dependency.group(1));
            if (id.find()) {
                managed.add(id.group(1));
            }
        }
        assertEquals(expected, managed,
                "the modules of the release reactor a program may use, and mc-semantic-ui, against mc-bom");
    }

    @Test
    void every_bundle_is_managed_with_type_pom() {
        List<String> bundleWithoutType = DEPENDENCY.matcher(read(root.resolve("mc-bom/pom.xml"))).results()
                .map(match -> match.group(1))
                .filter(entry -> entry.contains("-bundle</artifactId>") && !TYPE_POM.matcher(entry).find())
                .toList();
        assertEquals(List.of(), bundleWithoutType, "bundles managed without <type>pom</type>");
    }

    @Test
    void no_pom_but_mc_bom_manages_a_mindconnect_module() {
        Path bom = root.resolve("mc-bom/pom.xml");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path pom : files.filter(file -> file.endsWith("pom.xml") && !file.equals(bom) && !isBuildOutput(file))
                    .sorted().toList()) {
                Matcher management = DEPENDENCY_MANAGEMENT.matcher(read(pom));
                while (management.find()) {
                    DEPENDENCY.matcher(management.group(1)).results().map(match -> match.group(1))
                            .filter(entry -> OWN_GROUP.matcher(entry).find())
                            .map(entry -> ARTIFACT_ID.matcher(entry).results().map(id -> id.group(1)).findFirst().orElse("?"))
                            .filter(artifactId -> !artifactId.equals("mc-bom"))
                            .forEach(artifactId -> violations.add(root.relativize(pom) + ": " + artifactId));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot walk " + root, e);
        }
        assertEquals(List.of(), violations,
                "ai.mindconnect artifacts managed outside mc-bom; mc-bom is the one list, import it instead");
    }

    private boolean isBuildOutput(Path file) {
        for (Path part : root.relativize(file)) {
            String name = part.toString();
            if (name.equals("target") || name.equals("node_modules") || name.startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isForPrograms(String artifactId) {
        return !NOT_FOR_PROGRAMS.contains(artifactId) && !McModule.isDemo(artifactId)
                && !artifactId.endsWith("-app") && !artifactId.endsWith("-arch-tests");
    }

    private static List<String> moduleOf(String pom) {
        return MODULE.matcher(pom).results().map(match -> match.group(1)).toList();
    }

    private static String ownArtifactId(String pom) {
        Matcher id = ARTIFACT_ID.matcher(PARENT.matcher(pom).replaceFirst(""));
        if (!id.find()) {
            throw new IllegalStateException("A POM without artifactId");
        }
        return id.group(1);
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }
}

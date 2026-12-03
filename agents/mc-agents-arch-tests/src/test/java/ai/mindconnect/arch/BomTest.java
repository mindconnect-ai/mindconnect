package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The BOM a program imports, mc-bom, manages exactly the modules of the release reactor that a
 * program may depend on, and each entry bundle with type pom: a module added to the reactor and
 * forgotten in the BOM would leave its users to guess its version. Read from the POMs, since the
 * BOM is a list kept by hand.
 */
class BomTest {

    private static final Pattern MODULE = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>");
    private static final Pattern DEPENDENCY = Pattern.compile("(?s)<dependency>(.*?)</dependency>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>.*?</parent>");
    private static final Pattern TYPE_POM = Pattern.compile("<type>\\s*pom\\s*</type>");

    /** Release-reactor modules that are not published for programs to depend on, by artifact id. */
    private static final Set<String> NOT_FOR_PROGRAMS = Set.of(
            "mc-java-parent", "mc-agents-parent", "mc-workflow-parent", "mc-bom",
            "mc-arch-rules", "mc-agent-cli", "mc-agent-smoke-tests",
            "mc-agent-browser-tests");

    private final Path root = RepositoryRoot.find();

    @Test
    void the_bom_manages_every_module_a_program_may_depend_on_and_nothing_else() {
        Set<String> expected = new TreeSet<>();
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
        assertEquals(expected, managed, "the modules of the release reactor a program may use against mc-bom");
    }

    @Test
    void every_bundle_is_managed_with_type_pom() {
        List<String> bundleWithoutType = DEPENDENCY.matcher(read(root.resolve("mc-bom/pom.xml"))).results()
                .map(match -> match.group(1))
                .filter(entry -> entry.contains("-bundle</artifactId>") && !TYPE_POM.matcher(entry).find())
                .toList();
        assertEquals(List.of(), bundleWithoutType, "bundles managed without <type>pom</type>");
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

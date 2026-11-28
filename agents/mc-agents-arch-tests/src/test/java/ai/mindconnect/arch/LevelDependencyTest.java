package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The POM half of "no runtime module depends on a management module". The
 * ArchUnit rule sees only what the bytecode names, and the compiler copies a
 * constant into its user: a runtime class that reads a management constant
 * leaves no trace in its class file, yet still needs the dependency to compile.
 * Read from the POMs, the dependency shows either way.
 */
class LevelDependencyTest {

    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern DEPENDENCIES = Pattern.compile("<dependencies>(.*?)</dependencies>", Pattern.DOTALL);

    private final Path agents = Path.of("").toAbsolutePath().getParent();

    @Test
    void no_runtime_module_declares_a_management_module_as_dependency() throws IOException {
        List<String> management = artifactIdOfModuleIn(agents.resolve("management"));
        assertFalse(management.isEmpty(), "no management module found under " + agents.resolve("management"));

        List<String> offence = new ArrayList<>();
        for (Path pom : pomOfModuleIn(agents.resolve("runtime"))) {
            for (String dependency : dependencyOf(pom)) {
                if (management.contains(dependency)) {
                    offence.add(agents.relativize(pom) + " -> " + dependency);
                }
            }
        }
        assertTrue(offence.isEmpty(), "runtime modules that depend on a management module: " + offence);
    }

    private static List<Path> pomOfModuleIn(Path directory) throws IOException {
        try (Stream<Path> module = Files.list(directory)) {
            return module.map(each -> each.resolve("pom.xml")).filter(Files::isRegularFile).sorted().toList();
        }
    }

    private static List<String> artifactIdOfModuleIn(Path directory) throws IOException {
        List<String> artifactId = new ArrayList<>();
        for (Path pom : pomOfModuleIn(directory)) {
            artifactId.add(ownArtifactId(Files.readString(pom)));
        }
        return artifactId;
    }

    /** The module's own id: the first artifactId outside the parent declaration. */
    private static String ownArtifactId(String pom) {
        String withoutParent = pom.replaceFirst("(?s)<parent>.*?</parent>", "");
        Matcher id = ARTIFACT_ID.matcher(withoutParent);
        if (!id.find()) {
            throw new IllegalStateException("A POM without artifactId: " + pom.substring(0, Math.min(200, pom.length())));
        }
        return id.group(1);
    }

    /** What the module depends on; managed versions and plugins do not count. */
    private static List<String> dependencyOf(Path pom) throws IOException {
        String text = Files.readString(pom)
                .replaceFirst("(?s)<dependencyManagement>.*?</dependencyManagement>", "")
                .replaceFirst("(?s)<build>.*?</build>", "");
        Matcher block = DEPENDENCIES.matcher(text);
        List<String> dependency = new ArrayList<>();
        while (block.find()) {
            Matcher id = ARTIFACT_ID.matcher(block.group(1));
            while (id.find()) {
                dependency.add(id.group(1));
            }
        }
        return dependency;
    }
}

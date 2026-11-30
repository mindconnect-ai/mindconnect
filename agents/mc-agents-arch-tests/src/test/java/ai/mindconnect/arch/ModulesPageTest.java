package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The modules page, website/docs/agents/modules.md, names every module of the agents area and no
 * module that does not exist: it is a list kept by hand, and a reader who looks up a jar there
 * must find it, under the name the tree has.
 */
class ModulesPageTest {

    private static final Pattern FENCED_BLOCK = Pattern.compile("(?s)```.*?```");
    private static final Pattern CODE =Pattern.compile("`([^`]+)`");
    private static final Pattern MODULE_NAME = Pattern.compile("\\bmc-[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern MODULE = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>.*?</parent>");

    private final Path root = RepositoryRoot.find();

    @Test
    void the_page_names_every_module_of_the_agents_area() {
        Set<String> missing = new TreeSet<>(agentsModules());
        missing.removeAll(namedOnPage());
        assertEquals(Set.of(), missing, "agents modules that website/docs/agents/modules.md does not name");
    }

    @Test
    void every_module_the_page_names_exists() {
        Set<String> known = new TreeSet<>(agentsModules());
        MODULE.matcher(read(root.resolve("pom.xml"))).results()
                .map(match -> ownArtifactId(read(root.resolve(match.group(1)).resolve("pom.xml"))))
                .forEach(known::add);
        Set<String> unknown = new TreeSet<>(namedOnPage());
        unknown.removeAll(known);
        assertEquals(Set.of(), unknown, "modules named on website/docs/agents/modules.md that do not exist");
    }

    private Set<String> agentsModules() {
        try (Stream<Path> poms = Files.walk(root.resolve("agents"), 4)) {
            return poms.filter(path -> path.getFileName().toString().equals("pom.xml"))
                    .filter(path -> !path.toString().contains("/target/"))
                    .map(path -> ownArtifactId(read(path)))
                    .filter(id -> !id.endsWith("-parent") && !id.endsWith("-aggregator") && !id.endsWith("-arch-tests"))
                    .collect(Collectors.toCollection(TreeSet::new));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Set<String> namedOnPage() {
        Set<String> named = new TreeSet<>();
        String page = FENCED_BLOCK.matcher(read(root.resolve("website/docs/agents/modules.md"))).replaceAll("");
        Matcher code = CODE.matcher(page);
        while (code.find()) {
            MODULE_NAME.matcher(code.group(1)).results().map(MatchResult::group).forEach(named::add);
        }
        return named;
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

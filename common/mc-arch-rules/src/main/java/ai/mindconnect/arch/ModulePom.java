package ai.mindconnect.arch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One module's {@code pom.xml} as the POM rules read it. */
record ModulePom(Path path, String text) {

    static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");
    private static final Pattern PARENT = Pattern.compile("(?s)<parent>(.*?)</parent>");

    /** One forbidden dependency of a module. */
    record Offence(String pom, String module, String dependency) {
    }

    /**
     * Every module below the {@code directories} (relative to {@code root}), sorted per directory.
     * A directory without a module fails, so that a vacuous pass never looks green.
     */
    static List<ModulePom> under(Path root, Collection<String> directories) {
        List<ModulePom> poms = new ArrayList<>();
        for (String each : directories.stream().sorted().toList()) {
            List<Path> found = ModuleFileScanner.find(root.resolve(each), dir -> dir.getFileName().toString().equals("src"),
                    file -> file.getFileName().toString().equals("pom.xml"));
            if (found.isEmpty()) {
                throw new IllegalStateException("No module under " + root.resolve(each));
            }
            found.forEach(pom -> poms.add(new ModulePom(pom, read(pom))));
        }
        return poms;
    }

    /** The module's own id: the first artifactId outside the parent declaration. */
    String artifactId() {
        Matcher id = ARTIFACT_ID.matcher(PARENT.matcher(text).replaceFirst(""));
        if (!id.find()) {
            throw new IllegalStateException("A POM without artifactId: " + path);
        }
        return id.group(1);
    }

    Optional<String> parent() {
        Matcher parent = PARENT.matcher(text);
        if (!parent.find()) {
            return Optional.empty();
        }
        Matcher id = ARTIFACT_ID.matcher(parent.group(1));
        return id.find() ? Optional.of(id.group(1)) : Optional.empty();
    }

    /** The POM without managed versions, plugins and exclusions: what the module itself depends on. */
    String used() {
        return text.replaceAll("(?s)<dependencyManagement>.*?</dependencyManagement>", "")
                .replaceAll("(?s)<build>.*?</build>", "")
                .replaceAll("(?s)<exclusions>.*?</exclusions>", "");
    }

    /**
     * Every offence of a module that is not an exception, as {@code line} renders it, then every
     * exception without an offence, since the list of exceptions may only shrink.
     */
    static List<String> violations(List<Offence> offences, Map<String, String> exceptions,
                                   Function<Offence, String> line, String noLongerDeclares) {
        List<String> violations = new ArrayList<>();
        offences.stream().filter(one -> !exceptions.containsKey(one.module())).forEach(one -> violations.add(line.apply(one)));
        Set<String> offending = new TreeSet<>();
        offences.forEach(one -> offending.add(one.module()));
        new TreeSet<>(exceptions.keySet()).stream().filter(module -> !offending.contains(module))
                .forEach(module -> violations.add(module + ": listed as an exception but declares no "
                        + noLongerDeclares + " any more — remove it from the list"));
        return violations;
    }

    private static String read(Path pom) {
        try {
            return Files.readString(pom);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + pom, e);
        }
    }
}

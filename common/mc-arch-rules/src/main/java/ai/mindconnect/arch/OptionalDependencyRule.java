package ai.mindconnect.arch;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final Pattern OPTIONAL = Pattern.compile("<optional>\\s*true\\s*</optional>");

    /** Tools of the build that never reach whoever uses the module. */
    private static final Set<String> BUILD_TOOL = Set.of("lombok", "spring-boot-devtools",
            "spring-boot-configuration-processor");

    public OptionalDependencyRule {
        directories = Set.copyOf(directories);
    }

    /** Each offence as {@code <pom> -> <artifactId>}, the POM relative to the root, sorted by POM. */
    public List<String> offences() {
        return offencesFound().stream().map(one -> one.pom() + " -> " + one.dependency()).toList();
    }

    /**
     * What breaks the rule given the area's known exceptions, by module artifact id with the reason
     * as value: every offence of a module that is not an exception, and every exception that no
     * longer declares an optional dependency, since the list may only shrink. Empty when all holds.
     */
    public List<String> violations(Map<String, String> exceptions) {
        return ModulePom.violations(offencesFound(), exceptions,
                one -> one.pom() + " -> " + one.dependency() + ": optional outside a builder, starter or app",
                "optional dependency");
    }

    private List<ModulePom.Offence> offencesFound() {
        List<ModulePom.Offence> offences = new ArrayList<>();
        for (ModulePom pom : ModulePom.under(root, directories)) {
            String artifactId = pom.artifactId();
            if (mayDeclareOptional(artifactId)) {
                continue;
            }
            String where = root.relativize(pom.path()).toString();
            Matcher dependency = DEPENDENCY.matcher(pom.text());
            while (dependency.find()) {
                Matcher id = ModulePom.ARTIFACT_ID.matcher(dependency.group(1));
                if (OPTIONAL.matcher(dependency.group(1)).find() && id.find() && !BUILD_TOOL.contains(id.group(1))) {
                    offences.add(new ModulePom.Offence(where, artifactId, id.group(1)));
                }
            }
        }
        return offences;
    }

    private static boolean mayDeclareOptional(String artifactId) {
        return artifactId.endsWith("-builder") || artifactId.contains("-starter") || artifactId.endsWith("-app");
    }
}

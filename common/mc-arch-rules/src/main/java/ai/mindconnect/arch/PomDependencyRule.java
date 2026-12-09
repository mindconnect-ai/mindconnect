package ai.mindconnect.arch;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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

    private static final Pattern DEPENDENCIES = Pattern.compile("(?s)<dependencies>(.*?)</dependencies>");

    public PomDependencyRule {
        dependents = Set.copyOf(dependents);
        forbidden = Set.copyOf(forbidden);
    }

    /**
     * Each offence as {@code <pom> -> <artifactId>} or {@code <pom> -> parent <artifactId>},
     * the POM relative to the root, sorted by POM.
     */
    public List<String> offences() {
        List<ModulePom> dependentPoms = ModulePom.under(root, dependents);
        Set<String> dependentIds = artifactIdsOf(dependentPoms);
        Set<String> forbiddenIds = artifactIdsOf(ModulePom.under(root, forbidden));
        forbiddenIds.removeAll(dependentIds);

        List<String> offences = new ArrayList<>();
        for (ModulePom pom : dependentPoms) {
            String where = root.relativize(pom.path()).toString();
            pom.parent().filter(forbiddenIds::contains)
                    .ifPresent(parent -> offences.add(where + " -> parent " + parent));
            for (String dependency : dependenciesOf(pom)) {
                if (forbiddenIds.contains(dependency)) {
                    offences.add(where + " -> " + dependency);
                }
            }
        }
        return offences;
    }

    private static Set<String> artifactIdsOf(List<ModulePom> poms) {
        Set<String> ids = new HashSet<>();
        poms.forEach(pom -> ids.add(pom.artifactId()));
        return ids;
    }

    /** What the module depends on; managed versions, plugins and exclusions do not count. */
    private static List<String> dependenciesOf(ModulePom pom) {
        Matcher block = DEPENDENCIES.matcher(pom.used());
        List<String> dependencies = new ArrayList<>();
        while (block.find()) {
            Matcher id = ModulePom.ARTIFACT_ID.matcher(block.group(1));
            while (id.find()) {
                dependencies.add(id.group(1));
            }
        }
        return dependencies;
    }
}

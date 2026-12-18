package ai.mindconnect.arch;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final Pattern SCOPE = Pattern.compile("<scope>\\s*([^<\\s]+)\\s*</scope>");

    public PomGroupDependencyRule {
        dependents = Set.copyOf(dependents);
        allowed = Set.copyOf(allowed);
    }

    /** Each offence as {@code <pom> -> <groupId>:<artifactId>}, the POM relative to the root, sorted by POM. */
    public List<String> offences() {
        return offencesFound().stream().map(one -> one.pom() + " -> " + one.dependency()).toList();
    }

    /**
     * What breaks the rule given the known exceptions, by module artifact id with the reason as
     * value: every offence of a module that is not an exception, and every exception that no longer
     * declares such a dependency, since the list may only shrink. Empty when all holds.
     */
    public List<String> violations(Map<String, String> exceptions) {
        return ModulePom.violations(offencesFound(), exceptions, one -> one.pom() + " -> " + one.dependency(),
                groupPrefix + " dependency");
    }

    private List<ModulePom.Offence> offencesFound() {
        List<Path> allowedDirectories = allowed.stream().map(root::resolve).toList();
        List<ModulePom.Offence> offences = new ArrayList<>();
        for (ModulePom pom : ModulePom.under(root, dependents)) {
            if (allowedDirectories.stream().anyMatch(pom.path()::startsWith)) {
                continue;
            }
            String artifactId = pom.artifactId();
            String where = root.relativize(pom.path()).toString();
            Matcher dependency = DEPENDENCY.matcher(pom.used());
            while (dependency.find()) {
                String declaration = dependency.group(1);
                Matcher group = GROUP_ID.matcher(declaration);
                Matcher id = ModulePom.ARTIFACT_ID.matcher(declaration);
                Matcher scope = SCOPE.matcher(declaration);
                boolean test = scope.find() && scope.group(1).equals("test");
                if (!test && group.find() && group.group(1).startsWith(groupPrefix) && id.find()) {
                    offences.add(new ModulePom.Offence(where, artifactId, group.group(1) + ":" + id.group(1)));
                }
            }
        }
        return offences;
    }
}

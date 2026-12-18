package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * How the packages of the common modules are laid out: a module's classes live under its own base
 * package, {@code ai.mindconnect.} and the module name without {@code mc-} and without hyphens, a
 * technology or plugin suffix of the module name as a subpackage ({@code mc-shared-lock-pg} in
 * {@code ai.mindconnect.sharedlock.pg}); no two modules share a package; and the subpackages of one
 * technology know nothing of another's. Not frozen: the area holds no violation.
 */
@AnalyzeClasses(locations = AreaLocations.class)
class CommonPackageTest {

    /** The suffixes of a module name that become a subpackage of the base module's package. */
    private static final Set<String> SUBPACKAGE_SUFFIX = Set.of("file", "pg", "memory", "jsoup", "playwright", "spring",
            "plugin");

    /** The technologies whose subpackages do not depend on each other. */
    private static final Set<String> TECHNOLOGY = Set.of("file", "pg", "memory", "jsoup", "playwright");

    /** Modules whose base package does not follow from their name, each with why. */
    private static final Map<String, String> BASE_PACKAGE_EXCEPTION = Map.of(
            // the engine is one of several script languages, "mini" its name under ai.mindconnect.script
            "mc-script-mini", "ai.mindconnect.script.mini",
            // the rules are read by every area's arch tests, which all live in package ai.mindconnect.arch
            "mc-arch-rules", "ai.mindconnect.arch");

    @ArchTest
    static final ArchRule ownBasePackage = classes().should(liveUnderTheBasePackageOfTheirModule())
            .as("A common module's classes live under its own base package");

    @ArchTest
    static final ArchRule noSplitPackage = classes().should(notShareAPackageWithAnotherModule())
            .as("No two common modules share a package");

    @ArchTest
    static final ArchRule technologiesApart = classes().should(notDependOnAnotherTechnology())
            .as("A technology subpackage does not depend on another technology's");

    static String basePackage(String artifactId) {
        String exception = BASE_PACKAGE_EXCEPTION.get(artifactId);
        if (exception != null) {
            return exception;
        }
        String[] parts = artifactId.replaceFirst("^mc-", "").split("-");
        String last = parts[parts.length - 1];
        if (parts.length > 1 && SUBPACKAGE_SUFFIX.contains(last)) {
            return "ai.mindconnect." + String.join("", Arrays.copyOf(parts, parts.length - 1)) + "." + last;
        }
        return "ai.mindconnect." + String.join("", parts);
    }

    private static ArchCondition<JavaClass> liveUnderTheBasePackageOfTheirModule() {
        return new ArchCondition<>("live under the base package of their module") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                McModule.of(javaClass).ifPresent(module -> {
                    String base = basePackage(module);
                    String name = javaClass.getPackageName();
                    if (!name.equals(base) && !name.startsWith(base + ".")) {
                        events.add(SimpleConditionEvent.violated(javaClass,
                                javaClass.getName() + " of " + module + " is not under " + base));
                    }
                });
            }
        };
    }

    private static ArchCondition<JavaClass> notShareAPackageWithAnotherModule() {
        return new ArchCondition<>("not share a package with another module") {
            private final Map<String, Set<String>> modulesByPackage = new TreeMap<>();

            @Override
            public void init(Collection<JavaClass> allClasses) {
                modulesByPackage.clear();
            }

            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                McModule.of(javaClass).ifPresent(module -> modulesByPackage
                        .computeIfAbsent(javaClass.getPackageName(), name -> new TreeSet<>()).add(module));
            }

            @Override
            public void finish(ConditionEvents events) {
                modulesByPackage.forEach((name, modules) -> {
                    if (modules.size() > 1) {
                        events.add(SimpleConditionEvent.violated(name, "package " + name + " is split between " + modules));
                    }
                });
            }
        };
    }

    private static ArchCondition<JavaClass> notDependOnAnotherTechnology() {
        return new ArchCondition<>("not depend on another technology's subpackage") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                technologyOf(javaClass.getPackageName()).ifPresent(own -> javaClass.getDirectDependenciesFromSelf()
                        .forEach(dependency -> {
                            JavaClass target = dependency.getTargetClass().getBaseComponentType();
                            if (!target.getPackageName().startsWith("ai.mindconnect.")) {
                                return;
                            }
                            technologyOf(target.getPackageName()).filter(other -> !other.equals(own))
                                    .ifPresent(other -> events.add(SimpleConditionEvent.violated(javaClass,
                                            javaClass.getName() + " (" + own + ") depends on " + target.getName()
                                                    + " (" + other + ")")));
                        }));
            }
        };
    }

    private static Optional<String> technologyOf(String packageName) {
        return Arrays.stream(packageName.split("\\.")).filter(TECHNOLOGY::contains).findFirst();
    }
}

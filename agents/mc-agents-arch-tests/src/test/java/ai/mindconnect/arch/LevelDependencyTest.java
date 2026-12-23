package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The POM half of the level rules: the loop knows no session and no
 * management, the session and the tools level know no management, and nothing
 * below the platform knows the platform. The ArchUnit rules see only what
 * the bytecode names, and the compiler copies a constant into its user; read
 * from the POMs, the dependency shows either way (see {@link PomDependencyRule}).
 */
class LevelDependencyTest {

    private final Path root = RepositoryRoot.find();

    @Test
    void no_loop_module_declares_a_session_or_management_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/loop"),
                Set.of("agents/session", "agents/management"));
        assertEquals(List.of(), rule.offences(), "loop modules that depend on a higher level");
    }

    @Test
    void no_session_module_declares_a_management_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/session"), Set.of("agents/management"));
        assertEquals(List.of(), rule.offences(), "session modules that depend on a management module");
    }

    @Test
    void no_tools_module_declares_a_management_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/tools"), Set.of("agents/management"));
        assertEquals(List.of(), rule.offences(), "tools modules that depend on a management module");
    }

    @Test
    void no_management_module_declares_a_platform_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/management"), Set.of("agents/platform"));
        assertEquals(List.of(), rule.offences(), "management modules that depend on a platform module");
    }

    @Test
    void no_session_loop_or_shared_module_declares_a_platform_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/session", "agents/loop", "agents/shared"),
                Set.of("agents/platform"));
        assertEquals(List.of(), rule.offences(), "session, loop and shared modules that depend on a platform module");
    }

    @Test
    void no_tools_module_declares_a_platform_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/tools"), Set.of("agents/platform"));
        assertEquals(List.of(), rule.offences(), "tools modules that depend on a platform module");
    }

    /**
     * The platform modules outside agents/platform/spring know no module inside it, in any scope: they are
     * what another web framework serves too. Named one by one, since agents/platform/spring lies below
     * agents/platform and a module under both sets would count as a dependent.
     */
    @Test
    void no_platform_module_outside_platform_spring_declares_a_module_of_platform_spring_as_dependency() {
        Set<String> neutral = moduleDirectory(root, "agents/platform").collect(Collectors.toUnmodifiableSet());
        PomDependencyRule rule = new PomDependencyRule(root, neutral, Set.of(PLATFORM_SPRING));
        assertEquals(List.of(), rule.offences(), "platform modules outside " + PLATFORM_SPRING
                + " that depend on a module of it");
    }

    /**
     * Delivery modules (REST, screens, protocol, CLI) work with the
     * product core through its API modules; only starters and apps wire the
     * implementations. Held for the areas where it is true today: users,
     * credentials and extensions are still used through implementation
     * classes by mc-agent-security and mc-agent-admin-ui-rest.
     */
    @Test
    void no_delivery_module_declares_a_namespace_or_registry_implementation_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, delivery(root), Set.of(
                "agents/management/mc-namespace", "agents/management/mc-namespace-file",
                "agents/management/mc-namespace-pg",
                "agents/management/mc-agent-registry", "agents/management/mc-agent-registry-github",
                "agents/management/mc-agent-registry-file", "agents/management/mc-agent-registry-initialdata",
                "agents/management/mc-agent-registry-pg", "agents/management/mc-agent-registry-workflow"));
        assertEquals(List.of(), rule.offences(),
                "delivery modules that depend on an implementation of the namespaces or the registry");
    }

    /**
     * Spring lives in one folder: no module under agents/ outside
     * agents/platform/spring declares a Spring artifact (any
     * org.springframework groupId) as a direct dependency, test scope aside.
     * The product core, the tools and the Spring-free delivery modules are
     * plain Java, so that an embedded program never carries Spring. The demos
     * are left out ({@link DoNotIncludeDemos}): Spring is fine there.
     */
    @Test
    void no_module_outside_platform_spring_declares_a_spring_dependency_and_the_exceptions_only_shrink() {
        PomGroupDependencyRule rule = new PomGroupDependencyRule(root, Set.of("agents"),
                Set.of(PLATFORM_SPRING, DoNotIncludeDemos.DIRECTORY), "org.springframework");
        assertEquals(List.of(), rule.violations(SPRING_DECLARED_OUTSIDE_PLATFORM_SPRING),
                "modules outside " + PLATFORM_SPRING + " that depend on Spring");
    }

    /**
     * The two web frameworks of the platform stand side by side: a module of agents/platform/quarkus
     * knows no module of agents/platform/spring and the other way round, in any scope. What both serve
     * lies directly under agents/platform.
     */
    @Test
    void the_spring_and_the_quarkus_modules_of_the_platform_do_not_declare_each_other_as_dependency() {
        assertEquals(List.of(), new PomDependencyRule(root, Set.of(PLATFORM_QUARKUS), Set.of(PLATFORM_SPRING)).offences(),
                "modules of " + PLATFORM_QUARKUS + " that depend on a module of " + PLATFORM_SPRING);
        assertEquals(List.of(), new PomDependencyRule(root, Set.of(PLATFORM_SPRING), Set.of(PLATFORM_QUARKUS)).offences(),
                "modules of " + PLATFORM_SPRING + " that depend on a module of " + PLATFORM_QUARKUS);
    }

    /**
     * Quarkus lives in one folder, as Spring does: no module under agents/ outside
     * agents/platform/quarkus declares a Quarkus or Vert.x artifact as a direct dependency, test
     * scope aside. There are no exceptions.
     */
    @Test
    void no_module_outside_platform_quarkus_declares_a_quarkus_or_vertx_dependency() {
        for (String group : List.of("io.quarkus", "io.vertx")) {
            PomGroupDependencyRule rule = new PomGroupDependencyRule(root, Set.of("agents"),
                    Set.of(PLATFORM_QUARKUS, DoNotIncludeDemos.DIRECTORY), group);
            assertEquals(List.of(), rule.violations(Map.of()),
                    "modules outside " + PLATFORM_QUARKUS + " that depend on " + group);
        }
    }

    /** The one folder under agents/ whose modules may use Spring. */
    static final String PLATFORM_SPRING = "agents/platform/spring";

    /** The one folder under agents/ whose modules may use Quarkus, Vert.x and CDI. */
    static final String PLATFORM_QUARKUS = "agents/platform/quarkus";

    /**
     * The modules outside agents/platform/spring and the demos that declare a
     * Spring artifact today, by artifact id, each with why; held by the POM
     * rule above. The list only shrinks.
     */
    static final Map<String, String> SPRING_DECLARED_OUTSIDE_PLATFORM_SPRING = Map.of();

    /**
     * The modules outside agents/platform/spring whose classes use Spring
     * today, held by the bytecode rule in {@link AgentsArchitectureTest}:
     * those that declare it; none reaches it through a library of common/
     * without declaring it any more. The list only shrinks.
     */
    static final Map<String, String> SPRING_USED_OUTSIDE_PLATFORM_SPRING = SPRING_DECLARED_OUTSIDE_PLATFORM_SPRING;

    /**
     * The platform modules that are neither a starter nor an app: told by
     * artifact id, since the layout is flat (one folder per module, named
     * like it). Starters are mc-agent-starter-* and mc-agent-security, a
     * starter by content (the Spring Security auto-configuration that builds
     * core services); apps end in -app.
     */
    static Set<String> delivery(Path root) {
        return Stream.of("agents/platform", PLATFORM_SPRING)
                .flatMap(directory -> moduleDirectory(root, directory))
                .filter(directory -> !isStarterOrApp(directory.substring(directory.lastIndexOf('/') + 1)))
                .collect(Collectors.toUnmodifiableSet());
    }

    static boolean isStarterOrApp(String artifactId) {
        return artifactId.startsWith("mc-agent-starter-") || artifactId.equals("mc-agent-security")
                || artifactId.endsWith("-app");
    }

    /** The modules directly in {@code directory}: its sub-folders with a pom.xml. */
    private static Stream<String> moduleDirectory(Path root, String directory) {
        try (Stream<Path> child = Files.list(root.resolve(directory))) {
            return child.filter(each -> Files.isRegularFile(each.resolve("pom.xml")))
                    .map(each -> directory + "/" + each.getFileName()).sorted().toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list " + root.resolve(directory), e);
        }
    }
}

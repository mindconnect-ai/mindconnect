package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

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
     * Delivery modules (REST, screens, protocol, CLI, security) work with the
     * product core through its API modules; only starters and apps wire the
     * implementations. Held for the areas where it is true today: users,
     * credentials and extensions are still used through implementation
     * classes by mc-agent-security and mc-agent-admin-ui-rest.
     */
    @Test
    void no_delivery_module_declares_a_namespace_or_registry_implementation_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, DELIVERY, Set.of(
                "agents/management/mc-namespace", "agents/management/mc-namespace-file",
                "agents/management/mc-namespace-pg",
                "agents/management/mc-agent-registry", "agents/management/mc-agent-registry-github",
                "agents/management/mc-agent-registry-file", "agents/management/mc-agent-registry-initialdata",
                "agents/management/mc-agent-registry-pg", "agents/management/mc-agent-registry-workflow"));
        assertEquals(List.of(), rule.offences(),
                "delivery modules that depend on an implementation of the namespaces or the registry");
    }

    /** The platform modules that are neither a starter nor an app. */
    static final Set<String> DELIVERY = Set.of("agents/platform/responses-api", "agents/platform/rest",
            "agents/platform/ui", "agents/platform/cli", "agents/platform/mc-agent-security");
}

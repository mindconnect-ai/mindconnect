package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The POM half of the level rules: the loop knows no runtime and no
 * management, the runtime knows no management. The ArchUnit rules see only what
 * the bytecode names, and the compiler copies a constant into its user; read
 * from the POMs, the dependency shows either way (see {@link PomDependencyRule}).
 */
class LevelDependencyTest {

    private final Path root = RepositoryRoot.find();

    @Test
    void no_loop_module_declares_a_runtime_or_management_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/loop"),
                Set.of("agents/runtime", "agents/management"));
        assertEquals(List.of(), rule.offences(), "loop modules that depend on a higher level");
    }

    @Test
    void no_runtime_module_declares_a_management_module_as_dependency() {
        PomDependencyRule rule = new PomDependencyRule(root, Set.of("agents/runtime"), Set.of("agents/management"));
        assertEquals(List.of(), rule.offences(), "runtime modules that depend on a management module");
    }
}

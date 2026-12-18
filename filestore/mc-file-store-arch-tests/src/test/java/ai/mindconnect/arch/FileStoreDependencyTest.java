package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The POM half of "file stores know no agents": the area is taken without agents/, so
 * neither a dependency nor a parent of its modules may come from there. The
 * class rule alone would miss a constant the compiler copied (see
 * {@link PomDependencyRule}).
 */
class FileStoreDependencyTest {

    @Test
    void no_filestore_module_declares_a_module_of_the_agents_area_as_dependency_or_parent() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("filestore"), Set.of("agents"));
        assertEquals(List.of(), rule.offences(), "filestore modules that depend on the agents area");
    }
}

package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The POM half of "common knows no other area": every other area builds on common, so neither a
 * dependency nor a parent of a common module may come from one of them. The class rule alone would
 * miss a constant the compiler copied (see {@link PomDependencyRule}).
 */
class CommonDependencyTest {

    @Test
    void no_common_module_declares_a_module_of_another_area_as_dependency_or_parent() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("common"),
                Set.of("agents", "llm", "workflow", "conversation", "filestore", "taskqueue"));
        assertEquals(List.of(), rule.offences(), "common modules that depend on another area");
    }
}

package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The POM half of the vector store's rule: it lies under agents/ for now, yet
 * is a side area that a program takes without the agent runtime, so a
 * dependency from the rest of agents/ is a shared module, an {@code -api}
 * module or the area's parent.
 */
class VectorStoreDependencyTest {

    /** The offence names a shared module, an -api module or the parent all of agents/ builds on. */
    private static final Pattern ALLOWED = Pattern.compile(
            ".* -> (mc-agent-domain|mc-agent-scope|mc-agent-jackson|[\\w-]+-api|parent mc-agents-parent)");

    @Test
    void a_vector_store_module_takes_from_agents_only_the_shared_and_the_api_modules() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(),
                Set.of(AgentsArchitectureTest.VECTOR_STORE), Set.of("agents"));
        assertEquals(List.of(), rule.offences().stream().filter(offence -> !ALLOWED.matcher(offence).matches()).toList(),
                "vector store modules that depend on the agents area beyond its shared and -api modules");
    }
}

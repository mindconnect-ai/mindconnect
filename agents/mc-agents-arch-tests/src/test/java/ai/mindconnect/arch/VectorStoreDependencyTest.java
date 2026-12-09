package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The POM half of "the vector store knows no agents": it lies under agents/
 * for now, yet is a side area that any program takes without the agents, so
 * neither a dependency nor its parent may come from the rest of agents/.
 */
class VectorStoreDependencyTest {

    @Test
    void no_vector_store_module_declares_a_module_of_the_agents_area_as_dependency_or_parent() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(),
                Set.of(AgentsArchitectureTest.VECTOR_STORE, AgentsArchitectureTest.VECTOR_STORE_PGVECTOR),
                Set.of("agents"));
        assertEquals(List.of(), rule.offences(), "vector store modules that depend on the agents area");
    }
}

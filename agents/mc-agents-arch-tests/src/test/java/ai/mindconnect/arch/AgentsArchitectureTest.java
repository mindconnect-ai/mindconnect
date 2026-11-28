package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** The shared rules over every module the agents aggregator lists; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class)
class AgentsArchitectureTest {

    static final String VECTOR_STORE = "agents/vectorstore/mc-vector-store";
    static final String VECTOR_STORE_PGVECTOR = "agents/vectorstore/mc-vector-store-pgvector";

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /**
     * The agents know no conversations: a session keeps its messages in a
     * repository of its own, and conversations are an area of their own that
     * a bridge will join to sessions — the one place that may know both.
     */
    @ArchTest
    static final ArchRule agentsKnowNoConversations = noClasses().that().resideInAPackage("ai.mindconnect.agent..")
            .should().dependOnClassesThat().resideInAPackage("ai.mindconnect.conversation..")
            .as("Sessions: the agents know no conversations");

    /**
     * The runtime runs sessions; management administers and stores them and
     * builds on the runtime. A runtime that knew management would turn the
     * layers into a circle and pull stores and their formats into every
     * embedded program. Told apart by module directory, not by package: the
     * file tool repository of management lives in a tool package.
     */
    @ArchTest
    static final ArchRule runtimeKnowsNoManagement = noClasses().that(inModuleDirectory("agents/runtime/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/management/"))
            .as("Levels: no runtime module depends on a management module");

    /**
     * The loop turns one agent's turns; the runtime runs sessions on it and
     * management administers them. A loop that knew either would drag sessions,
     * stores and their formats into whoever only wants to loop over a model.
     */
    @ArchTest
    static final ArchRule loopKnowsNoHigherLevel = noClasses().that(inModuleDirectory("agents/loop/"))
            .should().dependOnClassesThat(inModuleDirectory("agents/runtime/").or(inModuleDirectory("agents/management/")))
            .as("Levels: no loop module depends on a runtime or management module");

    /**
     * The vector store is a side area that lies under agents/ for now: a
     * program takes it for its embeddings without the agents, so it names its
     * namespace and owners with what common/ offers, never with a type of agents/.
     */
    @ArchTest
    static final ArchRule vectorStoreKnowsNoAgents = noClasses().that(inVectorStore())
            .should().dependOnClassesThat(inModuleDirectory("agents/").and(DescribedPredicate.not(inVectorStore())))
            .as("Side areas: the vector store knows no agents");

    private static DescribedPredicate<JavaClass> inVectorStore() {
        return inModuleDirectory(VECTOR_STORE + "/").or(inModuleDirectory(VECTOR_STORE_PGVECTOR + "/"));
    }

    private static DescribedPredicate<JavaClass> inModuleDirectory(String directory) {
        return DescribedPredicate.describe("are compiled in a module under " + directory,
                javaClass -> javaClass.getSource()
                        .map(source -> source.getUri().toString().contains("/" + directory))
                        .orElse(false));
    }
}

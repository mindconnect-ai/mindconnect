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

    private static DescribedPredicate<JavaClass> inModuleDirectory(String directory) {
        return DescribedPredicate.describe("are compiled in a module under " + directory,
                javaClass -> javaClass.getSource()
                        .map(source -> source.getUri().toString().contains("/" + directory))
                        .orElse(false));
    }
}

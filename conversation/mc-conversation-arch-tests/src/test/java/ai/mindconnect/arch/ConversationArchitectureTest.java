package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** The shared rules over every module the conversation aggregator lists; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class)
class ConversationArchitectureTest {

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /** Not part of {@code conventions}: asserted here because this area holds no violation; see the rule. */
    @ArchTest
    static final ArchRule narrowMethods = McArchRules.narrowMethods;

    /**
     * Conversations know no agents: an agent is one kind of participant, and
     * agents will depend on conversations, never the other way round. The
     * namespace comes from the shared scope in common. Every package of
     * agents/ counts, not only ai.mindconnect.agent: namespaces and users live
     * there too.
     */
    @ArchTest
    static final ArchRule conversationsKnowNoAgents = noClasses().that().resideInAPackage("ai.mindconnect.conversation..")
            .should().dependOnClassesThat(PackageOwnership.definedOnlyUnder(RepositoryRoot.find(), "agents"))
            .as("Conversations know no agents");

    /**
     * The API is the domain and the ports, nothing more: what mc-conversation-api
     * ships may use the JDK, the shared paging types and Jackson's annotations,
     * so that a store or channel of someone else's pulls in no implementation.
     */
    @ArchTest
    static final ArchRule apiKnowsNoImplementation = classes()
            .that().resideInAnyPackage("ai.mindconnect.conversation.domain..", "ai.mindconnect.conversation.port..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "ai.mindconnect.conversation.domain..",
                    "ai.mindconnect.conversation.port..", "ai.mindconnect.common..",
                    "com.fasterxml.jackson.annotation..")
            .as("The conversation API knows no implementation");
}

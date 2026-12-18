package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** The shared rules over every module the file store aggregator lists; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class)
class FileStoreArchitectureTest {

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /** Not part of {@code conventions}: asserted here because this area holds no violation; see the rule. */
    @ArchTest
    static final ArchRule narrowMethods = McArchRules.narrowMethods;

    /**
     * File stores know no agents: an agent is one user of stored files among
     * others, and the agents depend on the file store, never the other way
     * round. The namespace comes from the shared scope in common.
     */
    @ArchTest
    static final ArchRule fileStoresKnowNoAgents = noClasses().that().resideInAPackage("ai.mindconnect.filestore..")
            .should().dependOnClassesThat(PackageOwnership.definedOnlyUnder(RepositoryRoot.find(), "agents"))
            .as("File stores know no agents");
}

package ai.mindconnect.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.nio.file.Path;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** The shared rules over every module the common aggregator lists; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class)
class CommonArchitectureTest {

    private static final Path ROOT = RepositoryRoot.find();

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /** Not part of {@code conventions}: asserted here because this area holds no violation; see the rule. */
    @ArchTest
    static final ArchRule narrowMethods = McArchRules.narrowMethods;

    /** Common knows no other area: every other area builds on it, never the other way round. */
    @ArchTest
    static final ArchRule commonKnowsNoOtherArea = noClasses().should().dependOnClassesThat(
            PackageOwnership.definedOnlyUnder(ROOT, "agents")
                    .or(PackageOwnership.definedOnlyUnder(ROOT, "llm"))
                    .or(PackageOwnership.definedOnlyUnder(ROOT, "workflow"))
                    .or(PackageOwnership.definedOnlyUnder(ROOT, "conversation"))
                    .or(PackageOwnership.definedOnlyUnder(ROOT, "filestore"))
                    .or(PackageOwnership.definedOnlyUnder(ROOT, "taskqueue")))
            .as("Common knows no other area");
}

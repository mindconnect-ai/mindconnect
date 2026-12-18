package ai.mindconnect.arch;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** The shared rules over every module the LLM aggregator lists, and the gateway's own; see mc-arch-rules. */
@AnalyzeClasses(locations = AreaLocations.class)
class LlmArchitectureTest {

    @ArchTest
    static final ArchTests conventions = ArchTests.in(McArchRules.class);

    /** Not part of {@code conventions}: asserted here because this area holds no violation; see the rule. */
    @ArchTest
    static final ArchRule narrowMethods = McArchRules.narrowMethods;

    /** The gateway stands on its own: a library user takes it without agents; of mindconnect only common/ comes along. */
    @ArchTest
    static final ArchRule gatewayKnowsOnlyCommon = noClasses().that().resideInAPackage("ai.mindconnect.llm..")
            .should().dependOnClassesThat(resideInAPackage("ai.mindconnect..")
                    .and(not(resideInAnyPackage("ai.mindconnect.llm..", "ai.mindconnect.common..",
                            "ai.mindconnect.filerepo..", "ai.mindconnect.jdbc..", "ai.mindconnect.scope..",
                            "ai.mindconnect.jackson..", "ai.mindconnect.plugin.."))))
            .as("The LLM gateway depends on no area but common/");

    /**
     * Whoever takes our standard models gets okhttp and Jackson with them; of mindconnect only the model API,
     * which they implement, and the mapper factory, which every mapper comes from. A model receives an
     * endpoint and a resolved request, never a stored config, so the management API, where configs, aliases,
     * fallbacks and retry policies live, is out of their reach, and so is the gateway API.
     */
    @ArchTest
    static final ArchRule standardModelsNeedOnlyTheModelApi = noClasses().that().resideInAPackage("ai.mindconnect.llm.model.standard..")
            .should().dependOnClassesThat(resideInAPackage("ai.mindconnect..")
                    .and(not(resideInAnyPackage("ai.mindconnect.llm.model.standard..", "ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port..",
                            "ai.mindconnect.jackson.."))))
            .as("The standard LLM models depend on the model API and the mapper factory alone");

    /** The AssemblyAI model stands where the standard models do: on the model API and the mapper factory alone. */
    @ArchTest
    static final ArchRule assemblyAiModelNeedsOnlyTheModelApi = noClasses().that().resideInAPackage("ai.mindconnect.llm.model.assemblyai..")
            .should().dependOnClassesThat(resideInAPackage("ai.mindconnect..")
                    .and(not(resideInAnyPackage("ai.mindconnect.llm.model.assemblyai..", "ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port..",
                            "ai.mindconnect.jackson.."))))
            .as("The AssemblyAI model depends on the model API and the mapper factory alone");

    /** The bottom of llm/: whoever writes a model takes the model API and nothing with it, not even a logging facade. */
    @ArchTest
    static final ArchRule modelApiNeedsOnlyTheJdk = classes().that().resideInAnyPackage("ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port..")
            .should().onlyDependOnClassesThat(resideInAnyPackage("java..", "ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port.."))
            .as("The LLM model API depends on the JDK alone");

    /** Whoever only calls a gateway takes the gateway API, and with it the model API whose values it shares. */
    @ArchTest
    static final ArchRule gatewayApiNeedsOnlyTheModelApi = classes().that().resideInAnyPackage("ai.mindconnect.llm.gateway.domain..", "ai.mindconnect.llm.gateway.port..")
            .should().onlyDependOnClassesThat(resideInAnyPackage("java..", "ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port..",
                    "ai.mindconnect.llm.gateway.domain..", "ai.mindconnect.llm.gateway.port.."))
            .as("The LLM gateway API depends on the JDK and the model API alone");

    /**
     * Whoever manages models, or writes a store, takes the management API; it names a provider by the model
     * API's identity and knows nothing of the gateways that route by its configs.
     */
    @ArchTest
    static final ArchRule managementApiNeedsOnlyTheModelApi = classes().that().resideInAnyPackage("ai.mindconnect.llm.management.domain..", "ai.mindconnect.llm.management.port..")
            .should().onlyDependOnClassesThat(resideInAnyPackage("java..", "org.slf4j..",
                    "ai.mindconnect.llm.model.domain..", "ai.mindconnect.llm.model.port..", "ai.mindconnect.llm.management.domain..", "ai.mindconnect.llm.management.port.."))
            .as("The LLM management API depends on the JDK, SLF4J and the model API alone");
}

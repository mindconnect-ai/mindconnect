package ai.mindconnect.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The POM half of the LLM area's dependency rules: the area is taken without agents/, and
 * inside it the module order holds — the model API at the bottom, the gateway API and the
 * management API on it side by side, the standard models on the model API alone. The class
 * rules alone would miss a constant the compiler copied (see {@link PomDependencyRule}).
 */
class LlmDependencyTest {

    @Test
    void no_llm_module_declares_a_module_of_the_agents_area_as_dependency_or_parent() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm"), Set.of("agents"));
        assertEquals(List.of(), rule.offences(), "llm modules that depend on the agents area");
    }

    @Test
    void the_model_api_names_no_other_module_of_the_area() {
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm/mc-llm-model-api"),
                ABOVE_THE_MODEL_API);
        assertEquals(List.of(), rule.offences(), "the model API depends on a module above it");
    }

    @Test
    void the_gateway_api_names_no_module_but_the_model_api() {
        Set<String> forbidden = new HashSet<>(ABOVE_THE_MODEL_API);
        forbidden.remove("llm/mc-llm-gateway-api");
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm/mc-llm-gateway-api"), forbidden);
        assertEquals(List.of(), rule.offences(), "the gateway API depends on more than the model API");
    }

    @Test
    void the_management_api_names_no_module_but_the_model_api() {
        Set<String> forbidden = new HashSet<>(ABOVE_THE_MODEL_API);
        forbidden.remove("llm/mc-llm-management-api");
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm/mc-llm-management-api"), forbidden);
        assertEquals(List.of(), rule.offences(), "the management API depends on more than the model API");
    }

    @Test
    void the_standard_models_name_no_module_of_the_area_but_the_model_api() {
        Set<String> forbidden = new HashSet<>(ABOVE_THE_MODEL_API);
        forbidden.remove("llm/mc-llm-model-standard");
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm/mc-llm-model-standard"), forbidden);
        assertEquals(List.of(), rule.offences(), "the standard models depend on more of llm/ than the model API");
    }

    @Test
    void the_assemblyai_model_names_no_module_of_the_area_but_the_model_api() {
        Set<String> forbidden = new HashSet<>(ABOVE_THE_MODEL_API);
        forbidden.remove("llm/mc-llm-model-assemblyai");
        PomDependencyRule rule = new PomDependencyRule(RepositoryRoot.find(), Set.of("llm/mc-llm-model-assemblyai"), forbidden);
        assertEquals(List.of(), rule.offences(), "the AssemblyAI model depends on more of llm/ than the model API");
    }

    /** Every module of the area but the model API: what stands above it. */
    private static final Set<String> ABOVE_THE_MODEL_API = Set.of("llm/mc-llm-gateway-api", "llm/mc-llm-management-api",
            "llm/mc-llm-model-standard", "llm/mc-llm-model-assemblyai", "llm/mc-llm-model-catalog", "llm/mc-llm-gateway", "llm/mc-llm-management", "llm/mc-llm-management-file",
            "llm/mc-llm-management-pg", "llm/mc-llm-builder", "llm/mc-llm-jackson", "llm/mc-llm-demo",
            "llm/mc-llm-gateway-app");
}

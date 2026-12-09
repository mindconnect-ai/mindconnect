package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.StepData;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;

/**
 * The step types a stored workflow can name, by type id: each class listed in
 * {@code META-INF/services/ai.mindconnect.workflow.domain.StepData}, under the id
 * its {@link StepData#getType()} returns.
 */
public final class StepTypeRegistry {

    /**
     * The class names steps were stored under before they were stored by type id. Fixed: a
     * workflow written then still names them so after the classes are renamed.
     */
    static final Map<String, String> STORED_CLASS_NAMES = Map.ofEntries(
            Map.entry("ai.mindconnect.workflow.domain.WorkflowData", "workflow"),
            Map.entry("ai.mindconnect.workflow.domain.BlockData", "block"),
            Map.entry("ai.mindconnect.workflow.domain.ForEachData", "foreach"),
            Map.entry("ai.mindconnect.workflow.domain.IfData", "if"),
            Map.entry("ai.mindconnect.workflow.domain.HaltData", "halt"),
            Map.entry("ai.mindconnect.workflow.domain.JumpToData", "jumpto"),
            Map.entry("ai.mindconnect.workflow.domain.AssignVariablesData", "assignvariables"),
            Map.entry("ai.mindconnect.workflow.domain.CallWorkflowData", "callworkflow"),
            Map.entry("ai.mindconnect.workflow.domain.CodeData", "code"),
            Map.entry("ai.mindconnect.workflow.domain.HttpCallData", "httpcall"),
            Map.entry("ai.mindconnect.workflow.step.form.FormStepData", "formstep"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.AgentCallData", "agentcall"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.ToolCallData", "toolcall"),
            Map.entry("ai.mindconnect.agent.tools.workflow.step.SandboxCodeData", "sandboxcode"));

    private static final Map<ClassLoader, StepTypeRegistry> BY_LOADER = new WeakHashMap<>();

    private final Map<String, Class<? extends StepData>> byId;

    private StepTypeRegistry(Map<String, Class<? extends StepData>> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    /**
     * The step types the current thread's class loader and this module's loader can see, found
     * once per loader.
     *
     * @throws IllegalStateException when two step types claim the same id
     */
    public static StepTypeRegistry current() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        ClassLoader key = context != null ? context : StepData.class.getClassLoader();
        synchronized (BY_LOADER) {
            return BY_LOADER.computeIfAbsent(key, StepTypeRegistry::load);
        }
    }

    private static StepTypeRegistry load(ClassLoader context) {
        Set<ClassLoader> loaders = new LinkedHashSet<>();
        loaders.add(StepData.class.getClassLoader());
        loaders.add(context);
        Map<String, Class<? extends StepData>> byId = new TreeMap<>();
        for (ClassLoader loader : loaders) {
            for (StepData step : ServiceLoader.load(StepData.class, loader)) {
                Class<? extends StepData> type = step.getClass();
                Class<? extends StepData> other = byId.putIfAbsent(step.getType(), type);
                if (other != null && other != type) {
                    throw new IllegalStateException("The step types " + other.getName() + " and "
                            + type.getName() + " both have the type id '" + step.getType() + "'");
                }
            }
        }
        return new StepTypeRegistry(byId);
    }

    /** The step type with the id {@code id}. */
    public Optional<Class<? extends StepData>> find(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    /** The step type a stored {@code "@class"} of a built-in step names, by its type id. */
    Optional<Class<? extends StepData>> findStoredClass(String className) {
        String id = STORED_CLASS_NAMES.get(className);
        return id != null ? find(id) : Optional.empty();
    }

    /** The id {@code step} is stored under, when its class is the step type registered under it. */
    public Optional<String> idOf(StepData step) {
        String id = step.getType();
        return byId.get(id) == step.getClass() ? Optional.of(id) : Optional.empty();
    }

    /** Every known type id, sorted. */
    public Set<String> ids() {
        return byId.keySet();
    }
}

package ai.mindconnect.workflow.edit;

import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.StepContainerData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;

/**
 * Keeps step names unique, since {@code jumpTo}, {@code resultFrom} and
 * {@link WorkflowMutator} address steps by name and would silently take the
 * first match. The names minted here are readable ({@code code_1}) because a
 * user has to see and type them.
 */
public final class StepNames {

    private StepNames() {}

    /** Every step name in the workflow, in tree order. */
    public static Set<String> allNames(WorkflowData wf) {
        Set<String> names = new LinkedHashSet<>();
        collect(wf.getSteps(), names);
        return names;
    }

    public static boolean isTaken(WorkflowData wf, String name) {
        return allNames(wf).contains(name);
    }

    /**
     * A name based on {@code base} that no step in {@code wf} holds yet:
     * {@code base}, else {@code base_2}, {@code base_3}, …
     */
    public static String uniqueName(WorkflowData wf, String base) {
        return uniqueName(allNames(wf), base);
    }

    private static String uniqueName(Set<String> taken, String base) {
        String root = (base == null || base.isBlank()) ? "step" : base.trim();
        if (!taken.contains(root)) return root;
        for (int i = 2; ; i++) {
            String candidate = root + "_" + i;
            if (!taken.contains(candidate)) return candidate;
        }
    }

    /**
     * Names unnamed steps and disambiguates duplicates a hand-edited file may
     * carry; idempotent.
     *
     * @return true if anything was renamed, i.e. the workflow needs saving
     */
    public static boolean ensureUnique(WorkflowData wf) {
        Set<String> taken = new LinkedHashSet<>();
        return ensureUnique(wf.getSteps(), taken);
    }

    private static boolean ensureUnique(List<StepData> steps, Set<String> taken) {
        if (steps == null) return false;
        boolean changed = false;
        for (StepData step : steps) {
            String name = step.getName();
            if (name == null || name.isBlank() || taken.contains(name)) {
                String base = (name == null || name.isBlank()) ? step.getType() : name;
                step.setName(uniqueName(taken, base));
                changed = true;
            }
            taken.add(step.getName());
            changed |= ensureUnique(childrenOf(step), taken);
        }
        return changed;
    }

    private static void collect(List<StepData> steps, Set<String> names) {
        if (steps == null) return;
        for (StepData step : steps) {
            if (step.getName() != null && !step.getName().isBlank()) {
                names.add(step.getName());
            }
            collect(childrenOf(step), names);
        }
    }

    /** Flattened across an if's branches: only used to walk names, so the branch does not matter. */
    private static List<StepData> childrenOf(StepData step) {
        if (step instanceof IfData ifData) {
            List<StepData> nested = new ArrayList<>();
            if (ifData.getConditions() != null) {
                for (IfData.Condition condition : ifData.getConditions()) {
                    if (condition.getThenBlock() != null) {
                        nested.addAll(condition.getThenBlock().getSteps());
                    }
                }
            }
            if (ifData.getElseBlock() != null) {
                nested.addAll(ifData.getElseBlock().getSteps());
            }
            return nested;
        }
        if (step instanceof StepContainerData container) {
            return container.getSteps();
        }
        return List.of();
    }
}

package ai.mindconnect.workflow.edit;

import ai.mindconnect.workflow.domain.BlockData;
import ai.mindconnect.workflow.domain.ForEachData;
import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.List;
import java.util.Objects;

/**
 * Server-side tree mutations on a {@link WorkflowData}, addressed by
 * {@code stepRef} — the step's name, which is unique within a workflow
 * (see {@link StepNames}). Every edit a UI offers becomes one call here, so
 * the diagram editor and the workflow admin share one mutation layer instead
 * of each inventing its own.
 *
 * <p>Names, not positions: a positional address shifts onto a different step
 * after a delete, while a name either still resolves or {@link #find} returns
 * {@code null} so the caller can answer "gone".
 */
public class WorkflowMutator {

    /** Where a step lives in the tree: which list, at which index. */
    public record StepLocation(List<StepData> siblings, int index, StepData step) {}

    /**
     * Returns {@code null} if no step matches; callers treat that as a stale
     * UI event and answer 404.
     */
    public StepLocation find(WorkflowData wf, String stepRef) {
        Objects.requireNonNull(stepRef);
        return findInList(wf.getSteps(), stepRef);
    }

    /**
     * The new step's name must be unique within the workflow; callers name it
     * with {@link StepNames#uniqueName}.
     *
     * @throws IllegalArgumentException if {@code afterStepRef} is not found
     */
    public void insertAfter(WorkflowData wf, String afterStepRef, StepData newStep) {
        StepLocation loc = find(wf, afterStepRef);
        if (loc == null) {
            throw new IllegalArgumentException("No step named '" + afterStepRef + "'");
        }
        loc.siblings.add(loc.index + 1, newStep);
    }

    /** For the edge between the start marker and the first step, where no "after" reference exists. */
    public void insertAtStart(WorkflowData wf, StepData newStep) {
        wf.getSteps().add(0, newStep);
    }

    /** Insertion position within a container's children. */
    public enum Position { FIRST, LAST }

    /**
     * {@code containerPath} names a container and, for an if, which branch of it:
     *
     * <ul>
     *   <li>{@code block:<stepName>} — into the steps of a {@link BlockData}</li>
     *   <li>{@code foreach:<stepName>} — into the body of a {@link ForEachData}</li>
     *   <li>{@code if:<stepName>:then:<idx>} — into the then-block of the
     *       {@code idx}-th condition of an {@link IfData}</li>
     *   <li>{@code if:<stepName>:else} — into the else-block of an If</li>
     * </ul>
     *
     * <p>Throws {@link IllegalArgumentException} if the path doesn't resolve.
     */
    public void insertIntoContainer(WorkflowData wf, String containerPath,
                                    Position pos, StepData newStep) {
        List<StepData> target = resolveContainerList(wf, containerPath);
        if (pos == Position.FIRST) {
            target.add(0, newStep);
        } else {
            target.add(newStep);
        }
    }

    private List<StepData> resolveContainerList(WorkflowData wf, String containerPath) {
        if (containerPath == null) {
            throw new IllegalArgumentException("containerPath must not be null");
        }
        String[] parts = containerPath.split(":");
        if (parts.length < 2) {
            throw new IllegalArgumentException("Malformed containerPath: " + containerPath);
        }
        String kind = parts[0];
        String stepName = parts[1];

        StepLocation loc = find(wf, stepName);
        if (loc == null) {
            throw new IllegalArgumentException("No step named '" + stepName + "' for container path " + containerPath);
        }
        return switch (kind) {
            case "block" -> {
                if (!(loc.step instanceof BlockData b)) {
                    throw new IllegalArgumentException(stepName + " is not a block");
                }
                yield b.getSteps();
            }
            case "foreach" -> {
                if (!(loc.step instanceof ForEachData fe)) {
                    throw new IllegalArgumentException(stepName + " is not a foreach");
                }
                yield fe.getSteps();
            }
            case "if" -> {
                if (!(loc.step instanceof IfData ifData)) {
                    throw new IllegalArgumentException(stepName + " is not an if");
                }
                if (parts.length < 3) {
                    throw new IllegalArgumentException("If path needs then:<idx> or else");
                }
                if ("else".equals(parts[2])) {
                    if (ifData.getElseBlock() == null) ifData.setElseBlock(new BlockData());
                    yield ifData.getElseBlock().getSteps();
                }
                if ("then".equals(parts[2])) {
                    if (parts.length < 4) {
                        throw new IllegalArgumentException("If then path needs branch index");
                    }
                    int idx = Integer.parseInt(parts[3]);
                    var conditions = ifData.getConditions();
                    if (conditions == null || idx >= conditions.length) {
                        throw new IllegalArgumentException("If branch index out of range: " + idx);
                    }
                    var cond = conditions[idx];
                    if (cond.getThenBlock() == null) cond.setThenBlock(new BlockData());
                    yield cond.getThenBlock().getSteps();
                }
                throw new IllegalArgumentException("Unknown if branch kind: " + parts[2]);
            }
            default -> throw new IllegalArgumentException("Unknown container kind: " + kind);
        };
    }

    /** Returns {@code false} if no such step exists, so the caller can tell a stale UI from a delete. */
    public boolean delete(WorkflowData wf, String stepRef) {
        StepLocation loc = find(wf, stepRef);
        if (loc == null) return false;
        loc.siblings.remove(loc.index);
        return true;
    }

    /**
     * The caller checks {@code newName} with {@link StepNames#isTaken}: a duplicate
     * name would make this mutator and the engine's {@code jumpTo} resolve to
     * whichever step comes first.
     *
     * @return true if a step was renamed; false if {@code stepRef} not found
     */
    public boolean rename(WorkflowData wf, String stepRef, String newName) {
        StepLocation loc = find(wf, stepRef);
        if (loc == null) return false;
        loc.step.setName(newName);
        return true;
    }

    private StepLocation findInList(List<StepData> steps, String ref) {
        if (steps == null) return null;
        for (int i = 0; i < steps.size(); i++) {
            StepData step = steps.get(i);
            if (ref.equals(step.getName())) {
                return new StepLocation(steps, i, step);
            }
            // Step names are unique within a workflow, so the first hit is the only hit.
            StepLocation nested = findInside(step, ref);
            if (nested != null) return nested;
        }
        return null;
    }

    private StepLocation findInside(StepData step, String ref) {
        if (step instanceof IfData ifData) {
            if (ifData.getConditions() != null) {
                for (IfData.Condition c : ifData.getConditions()) {
                    if (c.getThenBlock() != null) {
                        StepLocation hit = findInList(c.getThenBlock().getSteps(), ref);
                        if (hit != null) return hit;
                    }
                }
            }
            if (ifData.getElseBlock() != null) {
                return findInList(ifData.getElseBlock().getSteps(), ref);
            }
            return null;
        }
        if (step instanceof ForEachData fe) {
            return findInList(fe.getSteps(), ref);
        }
        if (step instanceof BlockData block) {
            return findInList(block.getSteps(), ref);
        }
        return null;
    }
}

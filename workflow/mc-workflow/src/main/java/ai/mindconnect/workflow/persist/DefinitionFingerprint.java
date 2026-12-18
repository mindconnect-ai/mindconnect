package ai.mindconnect.workflow.persist;

import ai.mindconnect.common.crypto.Sha256;
import ai.mindconnect.workflow.domain.IfData;
import ai.mindconnect.workflow.domain.StepContainerData;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.List;

/**
 * A fingerprint of a workflow's <em>shape</em>: the order, nesting, names and
 * types of its steps. Not a hash of the whole definition: a suspended instance
 * resumes by index, so editing a step's body keeps it valid, while inserting,
 * deleting, reordering or renaming a step must invalidate it.
 */
public final class DefinitionFingerprint {

    private DefinitionFingerprint() {}

    public static String of(WorkflowData workflow) {
        StringBuilder shape = new StringBuilder();
        appendSteps(shape, workflow.getSteps());
        return Sha256.hex(shape.toString());
    }

    private static void appendSteps(StringBuilder out, List<StepData> steps) {
        out.append('[');
        if (steps != null) {
            for (StepData step : steps) {
                out.append(step.getType()).append(':').append(step.getName());
                appendChildren(out, step);
                out.append(',');
            }
        }
        out.append(']');
    }

    private static void appendChildren(StringBuilder out, StepData step) {
        if (step instanceof IfData ifData) {
            if (ifData.getConditions() != null) {
                for (IfData.Condition condition : ifData.getConditions()) {
                    out.append("then");
                    appendSteps(out, condition.getThenBlock() == null
                            ? null : condition.getThenBlock().getSteps());
                }
            }
            out.append("else");
            appendSteps(out, ifData.getElseBlock() == null
                    ? null : ifData.getElseBlock().getSteps());
        } else if (step instanceof StepContainerData container) {
            appendSteps(out, container.getSteps());
        }
    }
}

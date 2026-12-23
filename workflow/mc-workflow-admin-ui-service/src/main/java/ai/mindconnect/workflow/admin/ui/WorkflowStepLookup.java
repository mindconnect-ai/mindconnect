package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.StepNames;
import ai.mindconnect.workflow.edit.WorkflowMutator;

import java.util.regex.Pattern;

/** Workflow admin UI: finds a step by the name a button carries, through the mutator the diagram editor shares, and says why a name cannot be a step's. */
final class WorkflowStepLookup {

    private static final Pattern ILLEGAL_IN_NAME = Pattern.compile("[/\\\\]");

    private final WorkflowMutator mutator;

    WorkflowStepLookup(WorkflowMutator mutator) {
        this.mutator = mutator;
    }

    WorkflowMutator mutator() {
        return mutator;
    }

    WorkflowMutator.StepLocation requireLocation(WorkflowData data, String ref) {
        WorkflowMutator.StepLocation loc = mutator.find(data, ref);
        if (loc == null) {
            throw new NoSuchStepException(ref);
        }
        return loc;
    }

    StepData requireStep(WorkflowData data, String ref) {
        return requireLocation(data, ref).step();
    }

    String rejectName(WorkflowData data, String currentRef, String name) {
        if (name.isBlank()) {
            return "A step needs a name — it is how the editor and jumpTo address it.";
        }
        if (ILLEGAL_IN_NAME.matcher(name).find()) {
            return "A step name cannot contain '/' or '\\'.";
        }
        if (!name.equals(currentRef) && StepNames.isTaken(data, name)) {
            return "Another step is already called '" + name + "'.";
        }
        return null;
    }
}

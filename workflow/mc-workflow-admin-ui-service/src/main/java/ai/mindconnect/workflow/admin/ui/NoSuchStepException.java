package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.common.NotFoundException;

/** Workflow admin UI: the step or parameter a button pointed at is gone, answered as not found instead of a stack trace. */
public class NoSuchStepException extends NotFoundException {

    public NoSuchStepException(String ref) {
        super("No step named '" + ref + "' — it may have been deleted or renamed.");
    }
}

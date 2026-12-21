package ai.mindconnect.workflow.admin.service;

import ai.mindconnect.common.NotFoundException;

/** No workflow is stored under the id. */
public class NoSuchWorkflowException extends NotFoundException {
    public NoSuchWorkflowException(String workflowId) {
        super("No such workflow: " + workflowId);
    }
}

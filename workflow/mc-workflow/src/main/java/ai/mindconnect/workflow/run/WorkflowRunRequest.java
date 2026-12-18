package ai.mindconnect.workflow.run;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowEventListener;

/**
 * What a {@link WorkflowRunner} runs: the workflow stored under {@code workflowId}, with its parameters, for
 * whom it is started, who listens to its steps live, and whether a finished run is kept as history (a halted
 * one always is). Start with {@link #of} and add what differs.
 *
 * @param workflowId the id the workflow is stored under; the steps find it, a kept run records it
 * @param startedBy  the user the run is started for, as a kept run records it; empty for nobody
 */
public record WorkflowRunRequest(String workflowId, WorkflowData workflow, Map<String, Object> params,
                                 Optional<String> startedBy, Optional<WorkflowEventListener> listener,
                                 boolean persist) {

    public WorkflowRunRequest {
        Objects.requireNonNull(workflow, "workflow");
        params = params == null ? Map.of() : params;
        startedBy = startedBy == null ? Optional.empty() : startedBy;
        listener = listener == null ? Optional.empty() : listener;
    }

    /** The workflow stored under {@code workflowId}, without parameters, for nobody, not kept when it finishes. */
    public static WorkflowRunRequest of(String workflowId, WorkflowData workflow) {
        return new WorkflowRunRequest(workflowId, workflow, Map.of(), Optional.empty(), Optional.empty(), false);
    }

    public WorkflowRunRequest withParams(Map<String, Object> params) {
        return new WorkflowRunRequest(workflowId, workflow, params, startedBy, listener, persist);
    }

    /** @param user the user the run is started for; {@code null} for nobody */
    public WorkflowRunRequest withStartedBy(String user) {
        return new WorkflowRunRequest(workflowId, workflow, params, Optional.ofNullable(user), listener, persist);
    }

    /** @param listener who observes the steps as they run; {@code null} for nobody */
    public WorkflowRunRequest withListener(WorkflowEventListener listener) {
        return new WorkflowRunRequest(workflowId, workflow, params, startedBy, Optional.ofNullable(listener), persist);
    }

    /** Keeps the run as history even when it finishes. */
    public WorkflowRunRequest withPersist(boolean persist) {
        return new WorkflowRunRequest(workflowId, workflow, params, startedBy, listener, persist);
    }
}

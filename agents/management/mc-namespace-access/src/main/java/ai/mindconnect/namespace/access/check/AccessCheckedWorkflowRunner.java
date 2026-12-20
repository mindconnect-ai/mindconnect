package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.run.WorkflowRunRequest;
import ai.mindconnect.workflow.run.WorkflowRunner;

/**
 * The runner as the registry hands it out, asking what the admin UI and the REST API ask: a stored workflow
 * starts and resumes only for whoever may {@link AccessAction#USE use} it, else {@link AccessDeniedException};
 * a run one may not see — in the checked run store — is not there to resume ({@link NotFoundException}). Work
 * for no user, the system's, runs everything. A workflow that is not stored (no id) has nothing to ask about.
 */
public final class AccessCheckedWorkflowRunner implements WorkflowRunner {

    private final WorkflowRunner runner;
    private final AccessGuard guard;
    private final WorkflowInstanceRepository workflowInstanceRepository;

    /** @param workflowInstanceRepository the checked run store, which says which runs one may see */
    public AccessCheckedWorkflowRunner(WorkflowRunner runner, AccessGuard guard,
                                       WorkflowInstanceRepository workflowInstanceRepository) {
        this.runner = runner;
        this.guard = guard;
        this.workflowInstanceRepository = workflowInstanceRepository;
    }

    @Override
    public RunReport run(WorkflowRunRequest request) {
        requireUse(request);
        return runner.run(request);
    }

    @Override
    public RunReport resume(WorkflowRunRequest request, WorkflowInstanceSnapshot snapshot) {
        requireUse(request);
        if (snapshot.getInstanceId() == null || workflowInstanceRepository.findById(snapshot.getInstanceId()).isEmpty()) {
            throw NotFoundException.of("Workflow run", snapshot.getInstanceId());
        }
        return runner.resume(request, snapshot);
    }

    @Override
    public RunReport traceReport(WorkflowInstanceSnapshot snapshot) {
        return runner.traceReport(snapshot);
    }

    private void requireUse(WorkflowRunRequest request) {
        if (request.workflowId() != null) {
            guard.require(AccessAction.USE, AccessResource.Workflow.of(request.workflowId()));
        }
    }
}

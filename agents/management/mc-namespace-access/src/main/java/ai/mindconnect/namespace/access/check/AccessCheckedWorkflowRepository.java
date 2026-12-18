package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stored workflow definitions as the registry hands them out — to the admin UI, the REST API, a registry
 * installer, the workflow tool:
 * saving and deleting one needs {@link AccessAction#MANAGE} on it, as whoever the current work runs for, and is
 * refused with {@link AccessDeniedException} otherwise; the system, which seeding and start-up run as, may. A
 * delete is told to the installation's {@link AccessGrantFollower}, so that the grants on the workflow's id go with it;
 * a workflow is not renamed, its id is its name. Reading is not checked: a workflow's grant restricts its chat
 * tool, which the tool hook asks, and running one reads it. The workflow area knows no access, so the registry's
 * store is decorated with this one ({@link AccessCheck}); each write goes through a {@link DefinitionWrite},
 * which also reports it to the audit. Runs are kept elsewhere and checked there ({@link AccessCheckedWorkflowInstanceRepository}).
 */
public final class AccessCheckedWorkflowRepository implements WorkflowDataRepository {

    private final WorkflowDataRepository workflowDataRepository;
    private final DefinitionWrite write;

    public AccessCheckedWorkflowRepository(WorkflowDataRepository workflowDataRepository, AccessGuard guard,
                                           AccessGrantFollower follower) {
        this.workflowDataRepository = workflowDataRepository;
        this.write = new DefinitionWrite(guard, follower);
    }

    @Override
    public List<String> listIds() {
        return workflowDataRepository.listIds();
    }

    @Override
    public Optional<WorkflowData> findById(String id) {
        return workflowDataRepository.findById(id);
    }

    /** Its id is its name: one that exists is changed, any other created. */
    @Override
    public void save(String id, WorkflowData workflow) {
        AccessResource.Workflow resource = AccessResource.Workflow.of(id);
        write.save(exists(id) ? Optional.of(resource) : Optional.empty(), resource,
                () -> workflowDataRepository.save(id, workflow));
    }

    /** Asked before the store is, whether there is one of that id or not: the answer tells nothing of what exists. */
    @Override
    public boolean delete(String id) {
        return write.delete(AccessResource.Workflow.of(id), () -> workflowDataRepository.delete(id));
    }

    @Override
    public boolean exists(String id) {
        return workflowDataRepository.exists(id);
    }
}

package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stored workflow definitions as the registry hands them out — to the admin UI, the REST API, a registry
 * installer, the workflow tool:
 * saving and deleting one needs {@link AccessAction#MANAGE} on it, as whoever the current work runs for, and is
 * refused with {@link AccessDeniedException} otherwise; the system, which seeding and start-up run as, may. A
 * delete is told to the installation's {@link AccessGuard}, so that the grants on the workflow's id go with it;
 * a workflow is not renamed, its id is its name. Reading is not checked: a workflow's grant restricts its chat
 * tool, which the tool hook asks, and running one reads it. The workflow area knows no access, so the registry's
 * store is decorated with this one ({@link CheckedManagement}); where no guard is installed nothing is checked or
 * told. Runs are kept elsewhere ({@code WorkflowInstanceRepository}) and are not checked here.
 */
public final class AccessCheckedWorkflowRepository implements WorkflowDataRepository {

    private final WorkflowDataRepository workflowDataRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessCheckedWorkflowRepository(WorkflowDataRepository workflowDataRepository,
                                           Supplier<Optional<AccessGuard>> guard) {
        this.workflowDataRepository = workflowDataRepository;
        this.guard = guard;
    }


    @Override
    public List<String> listIds() {
        return workflowDataRepository.listIds();
    }

    @Override
    public Optional<WorkflowData> findById(String id) {
        return workflowDataRepository.findById(id);
    }

    @Override
    public void save(String id, WorkflowData workflow) {
        manage(id);
        workflowDataRepository.save(id, workflow);
    }

    /** Asked before the store is, whether there is one of that id or not: the answer tells nothing of what exists. */
    @Override
    public boolean delete(String id) {
        manage(id);
        boolean deleted = workflowDataRepository.delete(id);
        if (deleted) {
            guard.get().ifPresent(found -> found.deleted(AccessResource.Workflow.of(id)));
        }
        return deleted;
    }

    @Override
    public boolean exists(String id) {
        return workflowDataRepository.exists(id);
    }

    private void manage(String id) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, AccessResource.Workflow.of(id)));
    }
}

package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stored workflows as the application's beans change them, a delete told to the installation's
 * {@link AccessGuard}, so that the grants on a workflow's id go with it — whoever deletes: the admin UI, the
 * REST API, a registry installer. A workflow is not renamed: its id is its name. The workflow area knows no
 * access, so the agents' side wraps the store where it hands it out; where no guard is installed nothing is
 * told.
 */
final class AccessFollowingWorkflowRepository implements WorkflowDataRepository {

    private final WorkflowDataRepository workflowDataRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    AccessFollowingWorkflowRepository(WorkflowDataRepository workflowDataRepository,
                                      Supplier<Optional<AccessGuard>> guard) {
        this.workflowDataRepository = workflowDataRepository;
        this.guard = guard;
    }

    /** {@code registry}'s store, telling the registry's guard, looked up at each delete. */
    static WorkflowDataRepository of(PluginRegistry registry) {
        return new AccessFollowingWorkflowRepository(registry.get(WorkflowDataRepository.class),
                () -> registry.find(AccessGuard.class));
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
        workflowDataRepository.save(id, workflow);
    }

    @Override
    public boolean delete(String id) {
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
}

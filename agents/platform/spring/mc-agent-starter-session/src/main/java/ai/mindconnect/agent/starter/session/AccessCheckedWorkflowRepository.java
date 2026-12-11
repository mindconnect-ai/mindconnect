package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stored workflows as whoever the current work runs for may see and write them — whoever asks: the admin
 * UI, the REST API, a registry installer. A workflow one may not {@link AccessAction#READ read} is not there:
 * not listed, not found, none to change or delete. Saving and deleting a workflow needs
 * {@link AccessAction#MANAGE} on it, asked of the installation's {@link AccessGuard}, and refuses with
 * {@link AccessDeniedException} otherwise. A delete is told to the {@link AccessGrantFollower} afterwards, so
 * that the grants on the workflow's id go with it. A workflow is not renamed: its id is its name. The
 * workflow area knows no access, so the agents' side wraps the store where it hands it out; where no guard is
 * installed nothing is checked, and where no follower is, nothing is told. The tool {@code workflow_<id>}
 * reads the registry's own store, which this does not wrap; its use is asked where the tool is offered.
 */
public final class AccessCheckedWorkflowRepository implements WorkflowDataRepository {

    private final WorkflowDataRepository workflowDataRepository;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;

    public AccessCheckedWorkflowRepository(WorkflowDataRepository workflowDataRepository,
                                           Supplier<Optional<AccessGuard>> guard,
                                           Supplier<Optional<AccessGrantFollower>> follower) {
        this.workflowDataRepository = workflowDataRepository;
        this.guard = guard;
        this.follower = follower;
    }

    /** {@code registry}'s store, asking the registry's guard and telling its follower, looked up at each write. */
    public static WorkflowDataRepository of(PluginRegistry registry) {
        return new AccessCheckedWorkflowRepository(registry.get(WorkflowDataRepository.class),
                () -> registry.find(AccessGuard.class), () -> registry.find(AccessGrantFollower.class));
    }

    @Override
    public List<String> listIds() {
        return workflowDataRepository.listIds().stream().filter(this::reads).toList();
    }

    @Override
    public Optional<WorkflowData> findById(String id) {
        return reads(id) ? workflowDataRepository.findById(id) : Optional.empty();
    }

    /** @throws NoSuchElementException for a stored workflow one may not read, as there were none */
    @Override
    public void save(String id, WorkflowData workflow) {
        if (workflowDataRepository.exists(id) && !reads(id)) {
            throw new NoSuchElementException("There is no workflow " + id);
        }
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, AccessResource.Workflow.of(id)));
        workflowDataRepository.save(id, workflow);
    }

    /** A workflow one may not read is not deleted, as one that does not exist. */
    @Override
    public boolean delete(String id) {
        if (!workflowDataRepository.exists(id) || !reads(id)) {
            return false;
        }
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, AccessResource.Workflow.of(id)));
        boolean deleted = workflowDataRepository.delete(id);
        if (deleted) {
            follower.get().ifPresent(found -> found.deleted(AccessResource.Workflow.of(id)));
        }
        return deleted;
    }

    @Override
    public boolean exists(String id) {
        return workflowDataRepository.exists(id) && reads(id);
    }

    private boolean reads(String id) {
        return guard.get().map(found -> found.allows(AccessAction.READ, AccessResource.Workflow.of(id))).orElse(true);
    }
}

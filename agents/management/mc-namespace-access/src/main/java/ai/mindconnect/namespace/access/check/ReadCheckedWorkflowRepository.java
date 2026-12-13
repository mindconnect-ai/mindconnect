package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * The stored workflows as whoever the current work runs for may see them — as a host hands the store out to its
 * doors: the admin UI, the REST API, a registry installer. A workflow one may not {@link AccessAction#READ read}
 * is not there: not listed, not found, none to change or delete. Writing is asked where the access plugin
 * decorates the registry's store ({@link AccessCheckedWorkflowRepository}). The tool {@code workflow_<id>} and
 * an ingestion read the registry's own store, which this does not wrap; the tool's use is asked where it is
 * offered, an ingestion's workflow is the store template's to name. Where no guard is installed nothing is
 * checked.
 */
public final class ReadCheckedWorkflowRepository implements WorkflowDataRepository {

    private final WorkflowDataRepository workflowDataRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public ReadCheckedWorkflowRepository(WorkflowDataRepository workflowDataRepository,
                                         Supplier<Optional<AccessGuard>> guard) {
        this.workflowDataRepository = workflowDataRepository;
        this.guard = guard;
    }

    /** {@code registry}'s store, asking the registry's guard, looked up at each call. */
    public static WorkflowDataRepository of(PluginRegistry registry) {
        return new ReadCheckedWorkflowRepository(registry.get(WorkflowDataRepository.class),
                () -> registry.find(AccessGuard.class));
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
        workflowDataRepository.save(id, workflow);
    }

    /** A workflow one may not read is not deleted, as one that does not exist. */
    @Override
    public boolean delete(String id) {
        return exists(id) && workflowDataRepository.delete(id);
    }

    @Override
    public boolean exists(String id) {
        return workflowDataRepository.exists(id) && reads(id);
    }

    private boolean reads(String id) {
        return guard.get().map(found -> found.allows(AccessAction.READ, AccessResource.Workflow.of(id))).orElse(true);
    }
}

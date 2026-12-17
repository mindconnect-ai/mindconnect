package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The stored workflow runs as the registry hands them out — to the admin UI, the REST API, a host. Work for no
 * user — the system's, which scheduled runs and start-up run as — sees and changes them all; a user:
 * <ul>
 *   <li>sees a run with {@link AccessAction#READ} on its workflow, and the run being their own or they overseeing
 *       the namespace's sessions; a run started for nobody only the overseers and those who may
 *       {@link AccessAction#MANAGE manage} the workflow see. One they may not see is not there;</li>
 *   <li>deletes a run they may see when it is their own, or with {@code MANAGE} on the workflow; one started for
 *       nobody the overseers may delete too. Otherwise {@link AccessDeniedException};</li>
 *   <li>saves a run anew where they may see the one stored under its id; a new run is saved;</li>
 *   <li>a run kept before runs named their stored workflow is known only by its workflow's name: only the
 *       overseers see and delete it.</li>
 * </ul>
 */
public final class AccessCheckedWorkflowInstanceRepository implements WorkflowInstanceRepository {

    private final WorkflowInstanceRepository workflowInstanceRepository;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    public AccessCheckedWorkflowInstanceRepository(WorkflowInstanceRepository workflowInstanceRepository,
                                                   AccessGuard guard, ScopeSupplier scope) {
        this.workflowInstanceRepository = workflowInstanceRepository;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public String save(WorkflowInstanceSnapshot snapshot) {
        if (snapshot.getInstanceId() != null) {
            workflowInstanceRepository.findById(snapshot.getInstanceId()).filter(stored -> !reads(stored))
                    .ifPresent(stored -> {
                        throw NotFoundException.of("Workflow run", stored.getInstanceId());
                    });
        }
        return workflowInstanceRepository.save(snapshot);
    }

    @Override
    public Optional<WorkflowInstanceSnapshot> findById(String instanceId) {
        return workflowInstanceRepository.findById(instanceId).filter(this::reads);
    }

    @Override
    public List<WorkflowInstanceSnapshot> findByWorkflow(String workflowId) {
        return workflowInstanceRepository.findByWorkflow(workflowId).stream().filter(this::reads).toList();
    }

    @Override
    public List<WorkflowInstanceSnapshot> findAll() {
        return workflowInstanceRepository.findAll().stream().filter(this::reads).toList();
    }

    /** {@code false} for a run there is none of or one may not see, as for one that does not exist. */
    @Override
    public boolean delete(String instanceId) {
        Optional<WorkflowInstanceSnapshot> found = findById(instanceId);
        if (found.isEmpty()) {
            return false;
        }
        Scope current = scope.get();
        if (current.userIfAny().isPresent()) {
            requireDelete(found.get(), current);
        }
        return workflowInstanceRepository.delete(instanceId);
    }

    private boolean reads(WorkflowInstanceSnapshot run) {
        Scope current = scope.get();
        if (current.userIfAny().isEmpty()) {
            return true;
        }
        if (run.getWorkflowId() == null) {
            return oversees();
        }
        AccessResource workflow = AccessResource.Workflow.of(run.getWorkflowId());
        if (!guard.allows(AccessAction.READ, workflow)) {
            return false;
        }
        String startedBy = run.getStartedBy();
        return startedBy != null
                ? startedBy.equals(current.user().value()) || oversees()
                : oversees() || guard.allows(AccessAction.MANAGE, workflow);
    }

    private void requireDelete(WorkflowInstanceSnapshot run, Scope current) {
        if (run.getWorkflowId() == null) {
            guard.require(AccessAction.READ, AccessResource.Session.any());
            return;
        }
        String startedBy = run.getStartedBy();
        boolean own = startedBy != null && startedBy.equals(current.user().value());
        if (own || startedBy == null && oversees()) {
            return;
        }
        guard.require(AccessAction.MANAGE, AccessResource.Workflow.of(run.getWorkflowId()));
    }

    /** Whether the caller oversees the namespace: may read every user's sessions. */
    private boolean oversees() {
        return guard.allows(AccessAction.READ, AccessResource.Session.any());
    }
}

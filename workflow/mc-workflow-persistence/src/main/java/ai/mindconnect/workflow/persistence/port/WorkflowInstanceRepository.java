package ai.mindconnect.workflow.persistence.port;

import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;

import java.util.List;
import java.util.Optional;

/**
 * Stores workflow runs: halted ones, so a run can be picked up later — after
 * an approval, after a delay, after a restart — and finished ones as history.
 * It stores a {@link WorkflowInstanceSnapshot}, because a live instance's
 * runtime collaborators cannot be written to disk.
 */
public interface WorkflowInstanceRepository {

    /**
     * Assigns an {@code instanceId} when the snapshot does not carry one yet.
     *
     * @return the id the snapshot is stored under
     */
    String save(WorkflowInstanceSnapshot snapshot);

    Optional<WorkflowInstanceSnapshot> findById(String instanceId);

    /** Most recently saved first. */
    List<WorkflowInstanceSnapshot> findByWorkflow(String workflowName);

    /** Most recently saved first. */
    List<WorkflowInstanceSnapshot> findAll();

    boolean delete(String instanceId);
}

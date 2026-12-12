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

    /**
     * The runs of the workflow stored under {@code workflowId}: those that name it, and older ones that name
     * no stored id and whose workflow name is {@code workflowId}. Most recently saved first.
     */
    List<WorkflowInstanceSnapshot> findByWorkflow(String workflowId);

    /** Most recently saved first. */
    List<WorkflowInstanceSnapshot> findAll();

    boolean delete(String instanceId);
}

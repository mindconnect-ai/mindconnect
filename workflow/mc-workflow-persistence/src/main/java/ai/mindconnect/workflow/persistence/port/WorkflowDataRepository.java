package ai.mindconnect.workflow.persistence.port;

import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.List;
import java.util.Optional;

/**
 * Stores workflow definitions, one per id — the single place a workflow is kept,
 * shared by every editor and runner; a port, so the apps never depend on a
 * particular backend.
 */
public interface WorkflowDataRepository {

    /** Sorted. */
    List<String> listIds();

    Optional<WorkflowData> findById(String id);

    /** Replaces any existing workflow under {@code id}. */
    void save(String id, WorkflowData workflow);

    /** Returns whether one was there. */
    boolean delete(String id);

    default boolean exists(String id) {
        return findById(id).isPresent();
    }
}

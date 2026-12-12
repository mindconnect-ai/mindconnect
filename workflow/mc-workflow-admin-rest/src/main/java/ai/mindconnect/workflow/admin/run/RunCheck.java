package ai.mindconnect.workflow.admin.run;

/**
 * What the host asks about the runs of stored workflows — whether whoever the request runs for may start one,
 * see one or delete one, and who that is — which the workflow area knows nothing about. It refuses by throwing
 * or, for what may be seen, by answering {@code false}.
 */
@FunctionalInterface
public interface RunCheck {

    /** Nothing to ask: every workflow runs, every run is seen and deleted, and runs are started for nobody. */
    RunCheck NONE = workflowId -> { };

    /** Returns where the workflow stored under {@code workflowId} may run, throws where it may not. */
    void require(String workflowId);

    /** The user a run started now is started for, as the run records it; {@code null} for nobody. */
    default String caller() {
        return null;
    }

    /**
     * Whether a run of the workflow stored under {@code workflowId}, started for {@code startedBy}
     * ({@code null} for nobody known), may be seen; one that may not is not there. {@code workflowId} is
     * {@code null} for a run kept before runs named their stored workflow, known only by the workflow's name.
     */
    default boolean reads(String workflowId, String startedBy) {
        return true;
    }

    /** Returns where such a run, one that may be seen, may be deleted; throws where it may not. */
    default void requireDelete(String workflowId, String startedBy) {
    }
}

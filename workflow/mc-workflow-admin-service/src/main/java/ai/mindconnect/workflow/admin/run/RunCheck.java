package ai.mindconnect.workflow.admin.run;

/**
 * What the host asks before a stored workflow runs — whether whoever the request runs for may start it, and
 * who that is — which the workflow area knows nothing about. It refuses by throwing. Which runs one may see
 * and delete the host's {@code WorkflowInstanceRepository} says: a run one may not see is not there.
 */
@FunctionalInterface
public interface RunCheck {

    /** Nothing to ask: every workflow runs, and runs are started for nobody. */
    RunCheck NONE = workflowId -> { };

    /** Returns where the workflow stored under {@code workflowId} may run, throws where it may not. */
    void require(String workflowId);

    /** The user a run started now is started for, as the run records it; {@code null} for nobody. */
    default String caller() {
        return null;
    }
}

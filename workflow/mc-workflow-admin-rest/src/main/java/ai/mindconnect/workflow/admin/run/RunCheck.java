package ai.mindconnect.workflow.admin.run;

/**
 * What the host asks before a stored workflow runs or resumes — whether whoever the request runs for may
 * start it — which the workflow area knows nothing about. It refuses by throwing.
 */
@FunctionalInterface
public interface RunCheck {

    /** Nothing to ask: every workflow runs. */
    RunCheck NONE = workflowId -> { };

    /** Returns where the workflow stored under {@code workflowId} may run, throws where it may not. */
    void require(String workflowId);
}

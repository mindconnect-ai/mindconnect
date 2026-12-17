package ai.mindconnect.workflow.execution;

/**
 * Observer for workflow execution lifecycle events.
 * All methods have empty default implementations so listeners only need to
 * override what they care about.
 */
public interface WorkflowEventListener {

    default void onStepStarting(StepInstance<?> stepInstance) {}

    default void onStepFinished(StepInstance<?> stepInstance) {}

    default void onStepFailed(StepInstance<?> stepInstance, Exception e) {}
}

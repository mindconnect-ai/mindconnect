package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.StepData;

/**
 * A {@link StepInstance} that owns and sequences child steps.
 *
 * @param <T> the container {@link StepData} type
 */
public interface StepContainerInstance<T extends StepData> extends StepInstance<T> {

    void jumpTo(String stepName);

    /** Null when finished. */
    StepData nextStep();

    /** Null when done. */
    StepInstance<?> executeNextStep() throws HaltException, StepExecutionException;

    void prepareExecutionOfContainer();

    /** Also called on halt or error. */
    void finishUpExecutionOfContainer();
}

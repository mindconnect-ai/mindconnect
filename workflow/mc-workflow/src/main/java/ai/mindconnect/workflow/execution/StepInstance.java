package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.StepData;

import java.util.List;

/**
 * Executable unit corresponding to one {@link StepData} configuration object.
 *
 * @param <T> the concrete {@link StepData} type this instance is configured by
 */
public interface StepInstance<T extends StepData> {

    /** Called once by the engine before {@link #execute()}. */
    void init(T stepData, StepContainerInstance<?> parent, WorkflowContext context);

    WorkflowContext getWorkflowContext();

    void setWorkflowContext(WorkflowContext context);

    T getConfig();

    VariableScope getVariableScope();

    /** A {@link HaltException} suspends the workflow; any other exception is an execution error. */
    void execute() throws Exception;

    Object getResult();

    StepExecutionInfo getStepExecutionInfo();

    void setStepExecutionInfo(StepExecutionInfo info);

    void setState(ExecutionState state);

    ExecutionState getState();

    /**
     * The instances this step ran, in execution order. On {@link StepInstance}
     * rather than {@link StepContainerInstance} because an {@link IfStep} runs its
     * selected branch without being a container. Empty for a plain leaf step.
     */
    List<StepInstance<?>> getChildInstances();
}

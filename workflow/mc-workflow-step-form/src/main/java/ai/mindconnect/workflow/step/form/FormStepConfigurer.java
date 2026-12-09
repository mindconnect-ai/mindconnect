package ai.mindconnect.workflow.step.form;

import ai.mindconnect.workflow.execution.WorkflowConfigurer;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;

/**
 * Registers the form step via {@code META-INF/services}, so no host app has to
 * know the step exists to run a workflow that uses it.
 */
public class FormStepConfigurer implements WorkflowConfigurer {

    @Override
    public void configure(WorkflowContextFactory factory) {
        factory.getStepInstanceFactory().register(FormStepData.class, FormStep::new);
    }
}

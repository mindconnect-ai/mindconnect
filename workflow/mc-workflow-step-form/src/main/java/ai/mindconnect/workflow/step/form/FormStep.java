package ai.mindconnect.workflow.step.form;

import ai.mindconnect.workflow.execution.BaseStepInstance;
import ai.mindconnect.workflow.execution.HaltException;

/**
 * Runs a {@link FormStepData} as a plain halt ({@link HaltException}); the form
 * is read from the definition by the admin, never here.
 */
public class FormStep extends BaseStepInstance<FormStepData> {

    @Override
    public void execute() throws HaltException {
        FormStepData cfg = getConfig();

        if (cfg.getCondition() != null && !cfg.getCondition().isBlank()) {
            boolean shouldHalt = Boolean.TRUE.equals(resolveExpression(cfg.getCondition()));
            if (!shouldHalt) {
                logDebug("form-step condition false — continuing without showing the form");
                return;
            }
        }

        logDebug("suspending to show form, next=%s", cfg.getNext());
        throw HaltException.builder()
                .stepInstance(this)
                .returnResult(cfg.isReturnResult())
                .next(cfg.getNext())
                .build();
    }
}

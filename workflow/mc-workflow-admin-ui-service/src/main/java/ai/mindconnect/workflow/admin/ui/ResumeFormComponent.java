package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowInstance;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import ai.mindconnect.workflow.step.form.FormStepData;
import ai.mindconnect.workflow.step.form.ParamFormFields;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Workflow admin UI: the form a halted run is continued with. A form step brings its own form, or names a scope
 * variable that holds one whose fields depend on runtime data; any other halt gets fields from its resume
 * parameters. The fields' ids become the parameters the run resumes with. The variable is read from the restored
 * instance, so the engine's own scope rules and fingerprint check apply.
 */
final class ResumeFormComponent {

    private final JsonMapperFactory json;
    private final ObjectMapper objectMapper;

    ResumeFormComponent(JsonMapperFactory json) {
        this.json = json;
        this.objectMapper = json.create();
    }

    UiForm render(HaltData halt, WorkflowData data, WorkflowInstanceSnapshot snapshot, String url) {
        if (halt instanceof FormStepData fs && fs.getFormFrom() != null && !fs.getFormFrom().isBlank()) {
            UiForm dynamic = dynamicForm(fs.getFormFrom(), data, snapshot);
            if (dynamic != null) {
                dynamic.action(UiAction.primary("go", "Continue").icon("forward")
                        .dispatch("POST", url, dynamic.getId()));
                return dynamic;
            }
        }
        if (halt instanceof FormStepData fs && fs.getForm() instanceof UiForm authored) {
            authored.action(UiAction.primary("go", "Continue").icon("forward")
                    .dispatch("POST", url, authored.getId()));
            return authored;
        }
        Schema expected = halt == null ? Schema.object() : halt.getResumeParams();
        UiForm form = UiForm.of("resume-form", ParamFormFields.isEmpty(expected)
                ? "Nothing is expected — continue where it stopped."
                : "This run is waiting for:");
        ParamFormFields.addTo(form, expected);
        form.action(UiAction.primary("go", "Continue").icon("forward").dispatch("POST", url, "resume-form"));
        return form;
    }

    private UiForm dynamicForm(String variable, WorkflowData data, WorkflowInstanceSnapshot snapshot) {
        WorkflowInstance instance =
                WorkflowInstanceSnapshots.restore(
                        data, snapshot, SpiWorkflowContextFactory.create(json).instantiate(data.getName()));
        Object value = instance.getVariableScope().getVariableValue(variable);
        if (value == null) {
            return null;
        }
        try {
            if (value instanceof String text) {
                return (UiForm) objectMapper.readValue(text, UiNode.class);
            }
            return (UiForm) objectMapper.convertValue(value, UiNode.class);
        } catch (RuntimeException | JacksonException e) {
            throw new IllegalStateException("formFrom variable '" + variable
                    + "' does not hold a valid form: " + e.getMessage(), e);
        }
    }
}

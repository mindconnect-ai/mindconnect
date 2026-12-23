package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: the dialog that asks for a new workflow's name, reopened with the typed name when it is rejected. */
final class NewWorkflowDialogComponent {

    private NewWorkflowDialogComponent() {
    }

    static UiPatch render(String name) {
        String formId = "wf-new-form";
        UiForm form = UiForm.of(formId, null);
        form.field(UiField.text("name", "Name", name)
                .asEditable().asRequired()
                .hint("Letters, digits, dot, dash, underscore — the name is also the file and URL id"));
        form.action(UiAction.primary("create", "Create").icon("add").dispatch("POST", BASE + "/create", formId));
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel").dispatch("POST", BASE + "/close-dialog"));
        return WorkflowDialogComponent.open("New workflow", form);
    }
}

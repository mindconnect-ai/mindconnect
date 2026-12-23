package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.addUrl;

/** Workflow admin UI: the dialog that picks the type and the optional name of a step to add to a container of the workflow. */
final class AddStepDialogComponent {

    private AddStepDialogComponent() {
    }

    static UiPatch render(String wf, String container) {
        UiForm form = UiForm.of("add-step", "Add step")
                .field(UiField.select("type", "Step type", "assignvariables",
                        StepMapper.typeOptions()).asEditable().asRequired())
                .field(UiField.text("name", "Name", null).asEditable()
                        .hint("Optional — a unique name is generated if you leave this empty."))
                .action(UiAction.primary("create", "Create").icon("add")
                        .dispatch("POST", addUrl(wf, container), "add-step"))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/close-dialog")));
        return WorkflowDialogComponent.open("Add step", form);
    }
}

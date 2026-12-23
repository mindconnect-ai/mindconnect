package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.step.form.ParamFormFields;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: the form a run is started from, one field per declared parameter; Run posts the form and gets the live-run page, which then opens the stream that starts the execution. */
final class RunFormPage {

    static final String PERSIST_FIELD = "__persist";

    private final WorkflowAdminService service;
    private final RememberedRunInput rememberedRunInput;

    RunFormPage(WorkflowAdminService service, RememberedRunInput rememberedRunInput) {
        this.service = service;
        this.rememberedRunInput = rememberedRunInput;
    }

    UiPage render(String wf) {
        WorkflowData data = service.require(wf);
        UiForm form = UiForm.of("run-form", "Run " + wf);
        ParamFormFields.addTo(form, data.getParams(),
                name -> WorkflowAdminAddress.browseUrl(wf, name),
                rememberedRunInput.of(wf, data));
        form.field(UiField.bool(PERSIST_FIELD, "Keep this run in history", false).asEditable()
                .hint("A run that halts is always kept, so it can be resumed."));
        form.action(UiAction.primary("run", "Run").icon("flash")
                .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/run/start", "run-form")));
        form.action(UiAction.secondary("back", "Back").icon("back")
                .onClick(UiTrigger.go(BASE + "/" + wf)));
        return UiPage.of(BASE + "/" + wf + "/run", form);
    }
}

package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.StepNames;
import ai.mindconnect.workflow.edit.WorkflowMutator;

import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.stepUrl;

/**
 * Workflow admin UI: the endpoints of one workflow's editor, its page and the steps' details, typed form, raw JSON,
 * adding and deleting. A step is addressed by its name; the raw JSON swaps the step wholesale, so it may change the
 * type and the children; a container to add to is "root", "after:name" or the mutator's own container address.
 */
@UiEndpoint(name = "WorkflowEditor", value = WorkflowAdminAddress.BASE)
public class WorkflowEditorUiService {

    private final WorkflowAdminService service;
    private final WorkflowPage workflowPage;
    private final WorkflowStepLookup stepLookup;
    private final StepJsonMapper stepJsonMapper;
    private final StepFormBuilder formBuilder;
    private final StepDetailDialogComponent stepDetailDialog;

    WorkflowEditorUiService(WorkflowAdminService service, WorkflowPage workflowPage, WorkflowStepLookup stepLookup,
                            StepJsonMapper stepJsonMapper, StepFormBuilder formBuilder) {
        this.service = service;
        this.workflowPage = workflowPage;
        this.stepLookup = stepLookup;
        this.stepJsonMapper = stepJsonMapper;
        this.formBuilder = formBuilder;
        this.stepDetailDialog = new StepDetailDialogComponent(stepJsonMapper);
    }

    @UiGet("/{wf}")
    public UiPage view(String wf) {
        return workflowPage.render(wf);
    }

    @UiGet("/{wf}/step/{ref}")
    public UiPatch stepDetails(String wf, String ref) {
        WorkflowData data = service.require(wf);
        return stepDetailDialog.render(wf, ref, stepLookup.requireStep(data, ref));
    }

    @UiGet("/{wf}/step/{ref}/edit")
    public UiPatch stepEdit(String wf, String ref) {
        WorkflowData data = service.require(wf);
        StepData step = stepLookup.requireStep(data, ref);
        UiForm form = formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json"));
        return WorkflowDialogComponent.open("Edit " + step.getType() + " step", form);
    }

    @UiGet("/{wf}/step/{ref}/json")
    public UiPatch stepJson(String wf, String ref) {
        WorkflowData data = service.require(wf);
        StepData step = stepLookup.requireStep(data, ref);
        return openJsonDialog(wf, ref, step, stepJsonMapper.toJson(step));
    }

    @UiPost("/{wf}/step/{ref}/json")
    public UiPatch stepJsonSave(String wf, String ref, Map<String, Object> form) {
        WorkflowData data = service.require(wf);
        WorkflowMutator.StepLocation loc = stepLookup.requireLocation(data, ref);
        String json = String.valueOf(form.get("json"));

        StepData replacement;
        try {
            replacement = stepJsonMapper.fromJson(json);
        } catch (StepJsonMapper.InvalidStepJsonException ex) {
            return openJsonDialog(wf, ref, loc.step(), json)
                    .toast(UiToast.error(ex.getMessage()).title("Invalid step JSON"));
        }

        loc.siblings().set(loc.index(), replacement);
        return saveAndRefresh(wf, data, UiToast.success("Step saved."));
    }

    @UiPost("/{wf}/step/{ref}/save")
    public UiPatch stepSave(String wf, String ref, Map<String, Object> form) {
        WorkflowData data = service.require(wf);
        StepData step = stepLookup.requireStep(data, ref);

        Object submitted = form.get("name");
        if (submitted != null) {
            String newName = String.valueOf(submitted).trim();
            String rejection = stepLookup.rejectName(data, ref, newName);
            if (rejection != null) {
                return WorkflowDialogComponent.open("Edit " + step.getType() + " step",
                        formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json")))
                        .toast(UiToast.error(rejection).title("Cannot rename step"));
            }
        }

        try {
            StepMapper.apply(step, form, stepJsonMapper);
        } catch (StepJsonMapper.InvalidStepJsonException ex) {
            UiForm edit = formBuilder.build(step, stepUrl(wf, ref, "save"), stepUrl(wf, ref, "json"));
            edit.getFields().stream().filter(field -> "variableAssignmentsJson".equals(field.getId()))
                    .forEach(field -> {
                        field.setValue(form.get("variableAssignmentsJson"));
                        field.error("Invalid JSON: " + ex.getMessage());
                    });
            return WorkflowDialogComponent.open("Edit " + step.getType() + " step", edit);
        }
        return saveAndRefresh(wf, data, UiToast.success("Step saved."));
    }

    @UiPost("/{wf}/step/{ref}/delete")
    public UiPatch stepDelete(String wf, String ref) {
        WorkflowData data = service.require(wf);
        if (!stepLookup.mutator().delete(data, ref)) {
            throw new NoSuchStepException(ref);
        }
        return saveAndRefresh(wf, data, null);
    }

    @UiGet("/{wf}/add/{container}")
    public UiPatch addPicker(String wf, String container) {
        return AddStepDialogComponent.render(wf, container);
    }

    @UiPost("/{wf}/add/{container}")
    public UiPatch addStep(String wf, String container, Map<String, Object> form) {
        WorkflowData data = service.require(wf);
        String type = String.valueOf(form.get("type"));
        StepData step = StepMapper.create(type);

        Object submitted = form.get("name");
        String wanted = submitted == null ? "" : String.valueOf(submitted).trim();
        if (!wanted.isEmpty()) {
            String rejection = stepLookup.rejectName(data, null, wanted);
            if (rejection != null) {
                return AddStepDialogComponent.render(wf, container)
                        .toast(UiToast.error(rejection).title("Cannot name step"));
            }
            step.setName(wanted);
        } else {
            step.setName(StepNames.uniqueName(data, type));
        }

        if (WorkflowUiBuilder.ROOT.equals(container)) {
            data.getSteps().add(step);
        } else if (container.startsWith("after:")) {
            stepLookup.mutator().insertAfter(data, container.substring("after:".length()), step);
        } else {
            stepLookup.mutator().insertIntoContainer(data, container, WorkflowMutator.Position.LAST, step);
        }
        return saveAndRefresh(wf, data, UiToast.success("Step added."));
    }

    private UiPatch openJsonDialog(String wf, String ref, StepData step, String json) {
        UiForm form = formBuilder.buildJson(
                step, json, stepUrl(wf, ref, "json"), stepUrl(wf, ref, "edit"));
        return WorkflowDialogComponent.open(step.getType() + " step — JSON", form);
    }

    private UiPatch saveAndRefresh(String wf, WorkflowData data, UiToast toast) {
        service.save(wf, data);
        UiPatch patch = WorkflowDialogComponent.close()
                .patch(UiPatch.Operation.replace("wf-body:" + wf, new WorkflowUiBuilder(wf).render(data)));
        return toast == null ? patch : patch.toast(toast);
    }
}

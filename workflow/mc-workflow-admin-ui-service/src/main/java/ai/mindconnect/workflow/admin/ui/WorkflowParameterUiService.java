package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.LinkedHashMap;
import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowParameterSchemaMapper.requireParam;

/** Workflow admin UI: the endpoints that add, edit, rename and delete a workflow's parameters; a rename keeps the declaration order, which is also the run form's order. */
@UiEndpoint(name = "WorkflowParameter", value = WorkflowAdminAddress.BASE)
public class WorkflowParameterUiService {

    private final WorkflowAdminService service;
    private final WorkflowPage workflowPage;

    WorkflowParameterUiService(WorkflowAdminService service, WorkflowPage workflowPage) {
        this.service = service;
        this.workflowPage = workflowPage;
    }

    @UiGet("/{wf}/params/new")
    public UiPatch paramNew(String wf) {
        service.require(wf);
        return WorkflowDialogComponent.open("Add parameter", WorkflowParameterFormComponent.render(wf, null, null, false));
    }

    @UiGet("/{wf}/params/{name}/edit")
    public UiPatch paramEdit(String wf, String name) {
        WorkflowData data = service.require(wf);
        Schema prop = requireParam(data, name);
        return WorkflowDialogComponent.open("Edit parameter '" + name + "'",
                WorkflowParameterFormComponent.render(wf, name, prop, data.getParams().isRequired(name)));
    }

    @UiPost("/{wf}/params/create")
    public UiPatch paramCreate(String wf, Map<String, Object> form) {
        return paramUpsert(wf, null, form);
    }

    @UiPost("/{wf}/params/{name}/save")
    public UiPatch paramSave(String wf, String name, Map<String, Object> form) {
        return paramUpsert(wf, name, form);
    }

    @UiPost("/{wf}/params/{name}/delete")
    public UiPatch paramDelete(String wf, String name) {
        WorkflowData data = service.require(wf);
        requireParam(data, name);
        data.getParams().getProperties().remove(name);
        data.getParams().getRequired().remove(name);
        return paramsSaveAndRefresh(wf, data, UiToast.success("Parameter '" + name + "' deleted."));
    }

    @UiPost("/{wf}/params/form")
    public UiPatch paramFormRefresh(String wf, Map<String, Object> form) {
        service.require(wf);
        return WorkflowDialogComponent.open("Add parameter", WorkflowParameterFormComponent.renderFrom(wf, null, form));
    }

    @UiPost("/{wf}/params/{name}/form")
    public UiPatch paramFormRefreshEdit(String wf, String name, Map<String, Object> form) {
        WorkflowData data = service.require(wf);
        requireParam(data, name);
        return WorkflowDialogComponent.open("Edit parameter '" + name + "'",
                WorkflowParameterFormComponent.renderFrom(wf, name, form));
    }

    private UiPatch paramUpsert(String wf, String originalName, Map<String, Object> form) {
        WorkflowData data = service.require(wf);
        Schema params = data.getParams();

        String name = String.valueOf(form.getOrDefault("name", "")).trim();
        String dialogTitle = originalName == null ? "Add parameter" : "Edit parameter '" + originalName + "'";
        if (name.isBlank()) {
            return WorkflowDialogComponent.open(dialogTitle, WorkflowParameterFormComponent.renderFrom(wf, originalName, form))
                    .toast(UiToast.error("The parameter needs a name.").title("Cannot save parameter"));
        }
        boolean rename = originalName == null || !originalName.equals(name);
        if (rename && params.getProperties().containsKey(name)) {
            return WorkflowDialogComponent.open(dialogTitle, WorkflowParameterFormComponent.renderFrom(wf, originalName, form))
                    .toast(UiToast.error("A parameter named '" + name + "' already exists.")
                            .title("Cannot save parameter"));
        }
        if (originalName != null) {
            requireParam(data, originalName);
        }

        Schema prop = WorkflowParameterSchemaMapper.schemaFrom(form);
        boolean required = Boolean.parseBoolean(String.valueOf(form.get("required")));

        if (originalName == null || originalName.equals(name)) {
            params.getProperties().put(name, prop);
        } else {
            Map<String, Schema> rebuilt = new LinkedHashMap<>();
            params.getProperties().forEach((key, value) ->
                    rebuilt.put(key.equals(originalName) ? name : key, key.equals(originalName) ? prop : value));
            params.getProperties().clear();
            params.getProperties().putAll(rebuilt);
            params.getRequired().remove(originalName);
        }
        params.getRequired().remove(name);
        if (required) {
            params.getRequired().add(name);
        }
        return paramsSaveAndRefresh(wf, data, UiToast.success("Parameter '" + name + "' saved."));
    }

    private UiPatch paramsSaveAndRefresh(String wf, WorkflowData data, UiToast toast) {
        service.save(wf, data);
        UiPatch patch = WorkflowDialogComponent.close()
                .patch(UiPatch.Operation.replace("wf-tabs:" + wf, workflowPage.tabs(wf, data, "params")));
        return toast == null ? patch : patch.toast(toast);
    }
}

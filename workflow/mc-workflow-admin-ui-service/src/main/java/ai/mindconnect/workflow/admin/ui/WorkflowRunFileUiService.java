package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.step.form.ParamFormFields;

import java.io.IOException;

/**
 * Workflow admin UI: the endpoints of the run form's file chooser: the dialog that lists a directory below the base
 * directory, and the pick that puts the chosen path, relative to the base directory, into the parameter's field.
 */
@UiEndpoint(name = "WorkflowRunFile", value = WorkflowAdminAddress.BASE)
public class WorkflowRunFileUiService {

    private final WorkflowAdminService service;
    private final RunFileBrowser fileBrowser;

    WorkflowRunFileUiService(WorkflowAdminService service, RunFileBrowser fileBrowser) {
        this.service = service;
        this.fileBrowser = fileBrowser;
    }

    @UiGet("/{wf}/browse/{param}")
    public UiPatch browse(String wf, String param, @UiQuery String dir) throws IOException {
        service.require(wf);
        return FileBrowserDialogComponent.render(wf, param, fileBrowser, dir);
    }

    @UiGet("/{wf}/browse/{param}/pick")
    public UiPatch pick(String wf, String param, @UiQuery String path) {
        WorkflowData data = service.require(wf);
        Schema prop = WorkflowParameterSchemaMapper.requireParam(data, param);
        String rel = fileBrowser.relativize(fileBrowser.resolveDirectoryOrFile(path));
        UiField field = ParamFormFields.field(param, prop, data.getParams().isRequired(param), rel,
                WorkflowAdminAddress.browseUrl(wf, param));
        return WorkflowDialogComponent.close().patch(UiPatch.Operation.replace(param, field));
    }
}

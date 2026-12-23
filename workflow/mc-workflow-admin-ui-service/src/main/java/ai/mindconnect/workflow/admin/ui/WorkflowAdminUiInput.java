package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;

import java.nio.file.Path;
import java.util.Objects;

/**
 * What a host hands in for the workflow admin's screens.
 *
 * @param service          the operations the screens and the REST API share
 * @param json             the host's mapper factory: steps, forms held in variables and a restored run's context are read with it
 * @param browseDirectory  the base directory the run form's file chooser browses; the user's home when null
 * @param runThreadContext what a run carries onto its thread; nothing when null
 * @param accessDialog     where the host opens who may use a workflow; null where it serves no such dialog
 */
public record WorkflowAdminUiInput(WorkflowAdminService service, JsonMapperFactory json, Path browseDirectory,
                                   RunThreadContext runThreadContext, WorkflowAccessDialog accessDialog) {

    public WorkflowAdminUiInput {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(json, "json");
        if (browseDirectory == null) browseDirectory = Path.of(System.getProperty("user.home"));
        if (runThreadContext == null) runThreadContext = RunThreadContext.NONE;
    }

    public static WorkflowAdminUiInput of(WorkflowAdminService service, JsonMapperFactory json) {
        return new WorkflowAdminUiInput(service, json, null, null, null);
    }

    public WorkflowAdminUiInput withBrowseDirectory(Path browseDirectory) {
        return new WorkflowAdminUiInput(service, json, browseDirectory, runThreadContext, accessDialog);
    }

    public WorkflowAdminUiInput withRunThreadContext(RunThreadContext runThreadContext) {
        return new WorkflowAdminUiInput(service, json, browseDirectory, runThreadContext, accessDialog);
    }

    public WorkflowAdminUiInput withAccessDialog(WorkflowAccessDialog accessDialog) {
        return new WorkflowAdminUiInput(service, json, browseDirectory, runThreadContext, accessDialog);
    }
}

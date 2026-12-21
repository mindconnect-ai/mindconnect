package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.run.ParamCoercion;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.Map;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;
import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.instanceUrl;

/**
 * Workflow admin UI: the endpoints of a workflow's kept runs: reopen one as the trace stored on the instance, delete
 * one, and continue a halted one. Continuing asks for what the halt waits for, then resumes with those values,
 * either at once or streamed in the two hops of a live run. A deleted halted run takes its resume state with it.
 */
@UiEndpoint(name = "WorkflowInstance", value = WorkflowAdminAddress.BASE)
public class WorkflowInstanceUiService {

    private final WorkflowAdminService service;
    private final RunThreadContext runThreadContext;
    private final ParamCoercion paramCoercion;
    private final WorkflowPage workflowPage;
    private final RunTracePage runTracePage;
    private final ResumeFormComponent resumeForm;
    private final LiveRunRegistry liveRunRegistry;

    WorkflowInstanceUiService(WorkflowAdminService service, RunThreadContext runThreadContext,
                              ParamCoercion paramCoercion, WorkflowPage workflowPage, RunTracePage runTracePage,
                              ResumeFormComponent resumeForm, LiveRunRegistry liveRunRegistry) {
        this.service = service;
        this.runThreadContext = runThreadContext;
        this.paramCoercion = paramCoercion;
        this.workflowPage = workflowPage;
        this.runTracePage = runTracePage;
        this.resumeForm = resumeForm;
        this.liveRunRegistry = liveRunRegistry;
    }

    @UiGet("/{wf}/instance/{id}/view")
    public UiPage viewInstance(String wf, String id) {
        return runTracePage.render(wf, service.traceReport(service.requireInstance(wf, id)));
    }

    @UiPost("/{wf}/instance/{id}/delete")
    public UiPage deleteInstance(String wf, String id) {
        service.deleteInstance(wf, id);
        return workflowPage.render(wf);
    }

    @UiPost("/{wf}/instance/{instanceId}/continue")
    public UiPatch continuePicker(String wf, String instanceId) {
        WorkflowData data = service.require(wf);
        WorkflowInstanceSnapshot snapshot = service.requireHalted(wf, instanceId);
        HaltData halt = WorkflowInstanceSnapshots.pendingHalt(data, snapshot).orElse(null);

        UiForm form = resumeForm.render(halt, data, snapshot, instanceUrl(wf, instanceId, "resume"));
        form.action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                .onClick(UiTrigger.api("POST", BASE + "/" + wf + "/close-dialog")));
        return WorkflowDialogComponent.open("Continue this run", form);
    }

    @UiPost("/{wf}/instance/{instanceId}/resume/start")
    public UiPage startResume(String wf, String instanceId, Map<String, Object> params) {
        WorkflowData data = service.require(wf);
        WorkflowInstanceSnapshot snapshot = service.requireHalted(wf, instanceId);
        return liveRunRegistry.park(wf, data, typedResumeParams(data, snapshot, params), true, snapshot);
    }

    @UiPost("/{wf}/instance/{instanceId}/resume")
    public UiPage resumeInstance(String wf, String instanceId, Map<String, Object> params) {
        WorkflowData data = service.require(wf);
        WorkflowInstanceSnapshot snapshot = service.requireHalted(wf, instanceId);
        Map<String, Object> typed = typedResumeParams(data, snapshot, params);
        WorkflowRunner.RunReport report = runThreadContext.call(() -> service.resume(wf, data, snapshot, typed));
        return runTracePage.render(wf, report);
    }

    private Map<String, Object> typedResumeParams(WorkflowData data, WorkflowInstanceSnapshot snapshot,
                                                  Map<String, Object> params) {
        Schema expected = WorkflowInstanceSnapshots.pendingHalt(data, snapshot)
                .map(HaltData::getResumeParams).orElse(null);
        return paramCoercion.coerce(expected, params);
    }
}

package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.List;

/** Workflow admin UI: the endpoints that inspect a run after it was rendered, from the reports the run store keeps: a step's details, log, instance JSON and scope, and the run's own scope as the run left it. */
@UiEndpoint(name = "WorkflowRunTrace", value = WorkflowAdminAddress.BASE)
public class WorkflowRunTraceUiService {

    private final RunStore runStore;
    private final RunTracePage runTracePage;

    WorkflowRunTraceUiService(RunStore runStore, RunTracePage runTracePage) {
        this.runStore = runStore;
        this.runTracePage = runTracePage;
    }

    @UiGet("/{wf}/run/{runId}/step/{index}/details")
    public UiPatch runStepDetails(String wf, String runId, int index) {
        return RunStepDetailDialogComponent.render(wf, runEntry(runId, index), runTracePage.declaredParams(wf));
    }

    @UiGet("/{wf}/run/{runId}/step/{index}/log")
    public UiPatch runStepLog(String wf, String runId, int index) {
        WorkflowRunner.RunEntry entry = runEntry(runId, index);
        return WorkflowDialogComponent.open("Log — " + entry.name(), RunStepDetailDialogComponent.logBody(entry));
    }

    @UiGet("/{wf}/run/{runId}/step/{index}/instance")
    public UiPatch runStepInstance(String wf, String runId, int index) {
        WorkflowRunner.RunEntry entry = runEntry(runId, index);
        UiNode body = UiText.of("run-instance", entry.instanceJson())
                .withCssClass("wf-run-json");
        return WorkflowDialogComponent.open("StepInstance — " + entry.name(), body);
    }

    @UiGet("/{wf}/run/{runId}/scope")
    public UiPatch runScope(String wf, String runId) {
        WorkflowRunner.RunReport report = runStore.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("This run is no longer available."));
        return WorkflowDialogComponent.open("Variable scope — " + wf,
                VariableScopeTreeComponent.render("run-scope", "Workflow instance", report.scope()));
    }

    @UiGet("/{wf}/run/{runId}/step/{index}/scope")
    public UiPatch runStepScope(String wf, String runId, int index) {
        WorkflowRunner.RunEntry entry = runEntry(runId, index);
        return WorkflowDialogComponent.open("Variable scope — " + entry.name(),
                VariableScopeTreeComponent.render("step-scope", entry.name() + "  (" + entry.type() + ")", entry.scope()));
    }

    private WorkflowRunner.RunEntry runEntry(String runId, int index) {
        WorkflowRunner.RunReport report = runStore.find(runId)
                .orElseThrow(() -> new IllegalArgumentException("This run is no longer available."));
        List<WorkflowRunner.RunEntry> steps = report.steps();
        if (index < 0 || index >= steps.size()) {
            throw new IllegalArgumentException("No step " + index + " in this run.");
        }
        return steps.get(index);
    }
}

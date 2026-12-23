package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.Map;
import java.util.Optional;

/**
 * Workflow admin UI: the endpoints that start a workflow's run: the run form, the plain run that
 * answers with the finished trace, and the streamed run in two hops. The first hop parks the inputs and answers with
 * the live-run page, so every patch finds its target on the page; the second is the page's stream, which starts
 * the run. The live address is also what a reloaded tab re-attaches to; an unknown run falls back to the run form.
 */
@UiEndpoint(name = "WorkflowRun", value = WorkflowAdminAddress.BASE)
public class WorkflowRunUiService {

    private final WorkflowAdminService service;
    private final RunThreadContext runThreadContext;
    private final SubmittedRunInputReader submittedRunInputReader;
    private final RunFormPage runFormPage;
    private final LiveRunRegistry liveRunRegistry;
    private final LiveRunExecution liveRunExecution;
    private final RunTracePage runTracePage;

    WorkflowRunUiService(WorkflowAdminService service, RunThreadContext runThreadContext,
                         SubmittedRunInputReader submittedRunInputReader, RunFormPage runFormPage,
                         LiveRunRegistry liveRunRegistry, LiveRunExecution liveRunExecution, RunTracePage runTracePage) {
        this.service = service;
        this.runThreadContext = runThreadContext;
        this.submittedRunInputReader = submittedRunInputReader;
        this.runFormPage = runFormPage;
        this.liveRunRegistry = liveRunRegistry;
        this.liveRunExecution = liveRunExecution;
        this.runTracePage = runTracePage;
    }

    @UiGet("/{wf}/run")
    public UiPage runForm(String wf) {
        return runFormPage.render(wf);
    }

    @UiPost("/{wf}/run")
    public UiPage run(String wf, Map<String, Object> submitted) {
        WorkflowData data = service.require(wf);
        SubmittedRunInput input = submittedRunInputReader.read(wf, data, submitted);

        WorkflowRunner.RunReport report = runThreadContext.call(
                () -> service.run(wf, data, input.typedValues(), null, input.persist()));
        return runTracePage.render(wf, report);
    }

    @UiPost("/{wf}/run/start")
    public UiPage startRun(String wf, Map<String, Object> submitted) {
        WorkflowData data = service.require(wf);
        SubmittedRunInput input = submittedRunInputReader.read(wf, data, submitted);
        return liveRunRegistry.park(wf, data, input.typedValues(), input.persist(), null);
    }

    @UiGet("/{wf}/run/live/{runId}")
    public UiPage liveRun(String wf, String runId) {
        Optional<LiveRun> found = liveRunRegistry.find(runId);
        if (found.isEmpty()) {
            return runFormPage.render(wf);
        }
        LiveRun run = found.get();
        if (run.report != null) {
            return runTracePage.render(wf, run.report);
        }
        return liveRunRegistry.page(wf, runId, run);
    }

    @UiGet(value = "/{wf}/run/live/{runId}/stream", stream = true)
    public UiResponse liveRunStream(String wf, String runId) {
        Optional<LiveRun> found = liveRunRegistry.find(runId);
        if (found.isEmpty()) {
            return UiResponse.notFound();
        }
        LiveRun run = found.get();
        Runnable executionInContextOfCaller = liveRunExecution.inContextOfCaller(run);
        return UiResponse.stream(page -> liveRunExecution.attach(run, page, executionInContextOfCaller));
    }
}

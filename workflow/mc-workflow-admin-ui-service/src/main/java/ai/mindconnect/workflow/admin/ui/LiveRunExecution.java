package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Workflow admin UI: runs the streamed workflow executions off the request thread, in the thread context of the request
 * that opened the stream. The first page that attaches starts the run; a later one re-attaches and gets the current
 * state as its first frame; one that attaches after the end gets the outcome replayed and its stream closed.
 */
final class LiveRunExecution implements AutoCloseable {

    private final WorkflowAdminService service;
    private final RunThreadContext runThreadContext;
    private final RunTracePage runTracePage;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    LiveRunExecution(WorkflowAdminService service, RunThreadContext runThreadContext, RunTracePage runTracePage) {
        this.service = service;
        this.runThreadContext = runThreadContext;
        this.runTracePage = runTracePage;
    }

    Runnable inContextOfCaller(LiveRun run) {
        return runThreadContext.carry(() -> execute(run));
    }

    void attach(LiveRun run, UiEventSink page, Runnable executionInContextOfCaller) {
        page.onClose(() -> run.progress.detach(page));
        run.progress.attach(page);

        if (run.isOver()) {
            if (run.report != null) {
                run.progress.finish(runTracePage.render(run.wf, run.report).getNode());
            } else {
                run.progress.fail(run.failure);
            }
            run.progress.complete();
        } else if (run.started.compareAndSet(false, true)) {
            executor.submit(executionInContextOfCaller);
        }
    }

    private void execute(LiveRun run) {
        try {
            WorkflowRunner.RunReport report;
            if (run.snapshot != null) {
                report = service.resume(run.wf, run.data, run.snapshot, run.typed, run.progress);
            } else {
                report = service.run(run.wf, run.data, run.typed, run.progress, run.persist);
            }
            run.report = report;
            run.progress.finish(runTracePage.render(run.wf, report).getNode());
        } catch (Exception e) {
            run.failure = e;
            run.progress.fail(e);
        } finally {
            run.progress.complete();
        }
    }

    @Override
    public void close() {
        executor.shutdown();
    }
}

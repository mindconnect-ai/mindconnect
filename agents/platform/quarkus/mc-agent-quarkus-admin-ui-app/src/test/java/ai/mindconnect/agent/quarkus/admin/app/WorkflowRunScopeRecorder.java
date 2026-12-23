package ai.mindconnect.agent.quarkus.admin.app;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.run.WorkflowRunRequest;
import ai.mindconnect.workflow.run.WorkflowRunner;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Records, around the runtime's workflow runner, the scope bound to the thread each run is made on. */
@Singleton
public class WorkflowRunScopeRecorder {

    /** A run as its thread saw it: the thread, and the namespace and user of the scope bound to it. */
    public record RunThread(String thread, String namespace, String user) {
    }

    private final List<RunThread> runThreads = new CopyOnWriteArrayList<>();

    public List<RunThread> runThreads() {
        return runThreads;
    }

    @Produces
    @Singleton
    Plugin recordingWorkflowRunner(ThreadBoundScopeSupplier scope) {
        return Plugin.of("test-workflow-run-scope-recorder", registry -> registry.decorate(WorkflowRunner.class,
                runner -> new WorkflowRunner() {
                    @Override
                    public RunReport run(WorkflowRunRequest request) {
                        Scope bound = scope.get();
                        runThreads.add(new RunThread(Thread.currentThread().toString(), bound.namespace().value(),
                                bound.userIfAny().map(Object::toString).orElse(null)));
                        return runner.run(request);
                    }

                    @Override
                    public RunReport resume(WorkflowRunRequest request, WorkflowInstanceSnapshot snapshot) {
                        return runner.resume(request, snapshot);
                    }

                    @Override
                    public RunReport traceReport(WorkflowInstanceSnapshot snapshot) {
                        return runner.traceReport(snapshot);
                    }
                }));
    }
}

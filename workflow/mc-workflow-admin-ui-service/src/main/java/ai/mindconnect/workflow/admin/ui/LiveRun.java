package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Workflow admin UI: one streamed run, parked with its inputs until the page's stream starts it; a snapshot makes it the resume of a halted instance, and the report is kept so a reload of the live address still shows the outcome. */
final class LiveRun {

    final String wf;
    final WorkflowData data;
    final Map<String, Object> typed;
    final boolean persist;
    final WorkflowInstanceSnapshot snapshot;
    final LiveRunProgress progress;
    final AtomicBoolean started = new AtomicBoolean();
    volatile WorkflowRunner.RunReport report;
    volatile Exception failure;

    LiveRun(String wf, WorkflowData data, Map<String, Object> typed, boolean persist,
            WorkflowInstanceSnapshot snapshot, String channelId) {
        this.wf = wf;
        this.data = data;
        this.typed = typed;
        this.persist = persist;
        this.snapshot = snapshot;
        this.progress = new LiveRunProgress(wf, channelId);
    }

    boolean isOver() {
        return report != null || failure != null;
    }
}

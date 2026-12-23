package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import ai.mindconnect.workflow.execution.StepContainerInstance;
import ai.mindconnect.workflow.execution.StepInstance;
import ai.mindconnect.workflow.execution.WorkflowEventListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Workflow admin UI: the progress of one live run, pushed over the run's stream to the page attached last. One row per
 * executed leaf step, since a container would sit "running" for a whole loop; every push replaces the whole panel,
 * so a page that attaches late or again misses nothing, and without a page the rows just accumulate. The channel id is
 * unique per run, because the client does not reconnect a channel it has seen.
 */
final class LiveRunProgress implements WorkflowEventListener {

    private final String wf;
    private final String channelId;
    private final List<LiveRunStepRow> rows = new ArrayList<>();
    private UiEventSink page;

    LiveRunProgress(String wf, String channelId) {
        this.wf = wf;
        this.channelId = channelId;
    }

    String channelId() {
        return channelId;
    }

    synchronized void attach(UiEventSink next) {
        UiEventSink previous = this.page;
        this.page = next;
        if (previous != null && previous != next) {
            try { previous.close(); } catch (Exception ignored) { }
        }
        push();
    }

    synchronized void detach(UiEventSink gone) {
        if (page == gone) {
            page = null;
        }
    }

    synchronized void complete() {
        if (page != null) {
            try { page.close(); } catch (Exception ignored) { }
        }
    }

    @Override
    public synchronized void onStepStarting(StepInstance<?> step) {
        if (step instanceof StepContainerInstance) return;
        var cfg = step.getConfig();
        rows.add(new LiveRunStepRow(step,
                cfg.getName() != null ? cfg.getName() : "(unnamed)", cfg.getType()));
        push();
    }

    @Override
    public synchronized void onStepFinished(StepInstance<?> step) {
        closeRow(step, "done", null);
    }

    @Override
    public synchronized void onStepFailed(StepInstance<?> step, Exception e) {
        closeRow(step, "error", e.getMessage());
    }

    synchronized void finish(UiNode finalView) {
        sendPatch(UiPatch.of().patch(UiPatch.Operation.replace(channelId, finalView)));
    }

    synchronized void fail(Exception e) {
        sendPatch(UiPatch.of()
                .patch(UiPatch.Operation.replace(channelId,
                        LiveRunProgressComponent.failed(channelId, wf, rows, String.valueOf(e.getMessage()))))
                .toast(UiToast.error(String.valueOf(e.getMessage())).title("Workflow run failed")));
    }

    synchronized UiNode progressNode() {
        return LiveRunProgressComponent.render(channelId, wf, rows);
    }

    private void closeRow(Object key, String state, String error) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            LiveRunStepRow row = rows.get(i);
            if (row.key == key && "running".equals(row.state)) {
                row.state = state;
                row.endMs = System.currentTimeMillis();
                row.error = error;
                break;
            }
        }
        push();
    }

    private void push() {
        sendPatch(UiPatch.of().patch(UiPatch.Operation.replace(channelId, progressNode())));
    }

    private void sendPatch(UiPatch patch) {
        if (page == null) {
            return;
        }
        try {
            page.patch(patch);
        } catch (Exception clientGoneWhileTheRunContinues) {
        }
    }
}

package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiIcon;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;

import java.util.List;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: the progress panel of a live run, in the row grammar of the editor and the finished trace; its header lives inside the streamed node, so the finished view replaces it instead of stacking a second bar. A run that failed before it had a trace ends as the trace does: under the trace's id, so the stream's target is gone from the page. */
final class LiveRunProgressComponent {

    private LiveRunProgressComponent() {
    }

    static UiNode render(String channelId, String wf, List<LiveRunStepRow> rows) {
        return panel(channelId, channelId, wf, rows,
                UiText.of(channelId + ":status", "Running…").withCssClass("wf-run-meta"));
    }

    static UiNode failed(String channelId, String wf, List<LiveRunStepRow> rows, String reason) {
        return panel(RunTracePage.nodeId(wf), channelId, wf, rows,
                UiText.of(channelId + ":status", "Failed: " + reason).withCssClass("wf-run-error-text"));
    }

    private static UiNode panel(String id, String channelId, String wf, List<LiveRunStepRow> rows, UiNode status) {
        UiStack panel = UiStack.of(id).gap(6);
        UiList header = UiList.of(channelId + ":header", wf).icon("workflow");
        header.action(UiAction.secondary(channelId + ":back", "Back to workflow").icon("back")
                .onClick(UiTrigger.go(BASE + "/" + wf)));
        panel.child(header);
        panel.child(status);
        UiStack list = UiStack.of(channelId + ":rows");
        list.withCssClass("wf-body");
        for (int i = 0; i < rows.size(); i++) {
            LiveRunStepRow row = rows.get(i);
            String rid = channelId + ":row:" + i;
            UiStack line = UiStack.of(rid)
                    .direction(UiStack.Direction.HORIZONTAL).gap(10)
                    .child(UiIcon.of(rid + ":icon",
                                    WorkflowUiBuilder.iconFor(row.type))
                            .withCssClass("wf-step-icon"))
                    .child(UiText.of(rid + ":type", row.type).withCssClass("wf-step-type"))
                    .child(UiText.of(rid + ":name", row.name).withCssClass("wf-step-name"));
            if (row.endMs > 0) {
                line.child(UiText.of(rid + ":duration", (row.endMs - row.startMs) + " ms")
                        .withCssClass("wf-run-meta"));
            }
            switch (row.state) {
                case "running" -> line.child(UiText.of(rid + ":state", "RUNNING")
                        .withCssClass("wf-run-state"));
                case "error" -> line.child(UiText.of(rid + ":state", "ERROR")
                        .withCssClass("wf-run-state wf-run-state--error"));
                default -> { }
            }
            if (row.error != null) {
                line.child(UiText.of(rid + ":error", row.error)
                        .withCssClass("wf-run-error-text"));
            }
            line.withCssClass("wf-step");
            list.child(line);
        }
        if (rows.isEmpty() && id.equals(channelId)) {
            list.child(UiText.of(channelId + ":empty", "Starting…"));
        }
        panel.child(list);
        return panel;
    }
}

package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;

import java.util.List;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.instanceUrl;

/** Workflow admin UI: a workflow's run history, every kept instance newest first; the instance is the record, and a halted one can be resumed. */
final class WorkflowRunHistoryComponent {

    private WorkflowRunHistoryComponent() {
    }

    static UiNode render(String wf, List<WorkflowInstanceSnapshot> runs) {
        UiStack box = UiStack.of("wf-runs:" + wf).gap(6);
        if (runs.isEmpty()) {
            box.child(UiText.of("wf-runs:" + wf + ":empty",
                    "No kept runs yet. Tick \"keep this run\" when running, or run a workflow "
                    + "that halts — those are always kept.").withCssClass("wf-run-meta"));
            return box;
        }
        for (WorkflowInstanceSnapshot r : runs) {
            box.child(runRow(wf, r));
        }
        return box;
    }

    private static UiNode runRow(String wf, WorkflowInstanceSnapshot r) {
        String id = "wf-run:" + wf + ":" + r.getInstanceId();
        WorkflowInstanceSnapshot.Status status = WorkflowAdminService.statusOf(r);
        String state = switch (status) {
            case FINISHED -> "✓ success";
            case HALTED -> "⏸ halted";
            case ERROR -> "✗ failed";
        };
        String css = switch (status) {
            case FINISHED -> "success";
            case HALTED -> "halted";
            case ERROR -> "error";
        };
        long when = r.getStartedAt() > 0 ? r.getStartedAt() : r.getSuspendedAt();

        UiStack row = UiStack.of(id).direction(UiStack.Direction.HORIZONTAL).gap(12)
                .child(UiText.of(id + ":when", RunText.stamp(when)).withCssClass("wf-run-meta"))
                .child(UiText.of(id + ":state", state)
                        .withCssClass("wf-run-state wf-run-state--" + css))
                .child(UiAction.secondary(id + ":view", "View")
                        .onClick(UiTrigger.api("GET", instanceUrl(wf, r.getInstanceId(), "view"))));
        if (status == WorkflowInstanceSnapshot.Status.HALTED) {
            row.child(UiAction.primary(id + ":resume", "Resume")
                    .dispatch("POST", instanceUrl(wf, r.getInstanceId(), "continue")));
        }
        row.child(UiAction.danger(id + ":delete", "Delete")
                .confirm(status == WorkflowInstanceSnapshot.Status.HALTED
                        ? "Delete this run? A halted run can no longer be resumed once deleted."
                        : "Delete this run from history?")
                .dispatch("POST", instanceUrl(wf, r.getInstanceId(), "delete")));
        row.withCssClass("wf-run-step");
        return row;
    }
}

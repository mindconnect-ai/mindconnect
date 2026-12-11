package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.admin.service.TaskMonitor;
import ai.mindconnect.agent.admin.ui.component.TaskMonitorComponent;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The task manager behind the header's task badge. While it is open the user
 * stream keeps it current, so there is no refresh button and nothing to poll.
 */
@RestController
@RequestMapping(TaskMonitorComponent.OPEN_URL)
public class TaskMonitorUiController {

    private final TaskMonitor monitor;
    private final ai.mindconnect.agent.scope.ScopeSupplier scope;

    public TaskMonitorUiController(TaskMonitor monitor, ai.mindconnect.agent.scope.ScopeSupplier scope) {
        this.monitor = monitor;
        this.scope = scope;
    }

    @GetMapping
    public UiPatch open(@CurrentUser UserId user) {
        UiDialog dialog = UiDialog.of("Task queue", null,
                TaskMonitorComponent.body(monitor.seenBy(monitor.snapshot(), user, scope.namespace()), user.value()));
        dialog.setId(TaskMonitorComponent.DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(TaskMonitorComponent.DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    @PostMapping("/close")
    public UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(TaskMonitorComponent.DIALOG_ID));
    }

    /**
     * The caller's own tasks only. The board is not re-sent here: the stream
     * delivers the resulting snapshot to every tab, this one included.
     */
    @PostMapping("/{taskId}/cancel")
    public UiPatch cancel(@PathVariable String taskId, @CurrentUser UserId user) {
        TaskMonitor.CancelResult result = monitor.cancel(taskId, user.value());
        UiToast toast = switch (result) {
            case CANCELLED -> UiToast.success("Cancel requested. A running task stops at its next checkpoint.");
            case ALREADY_FINISHED -> UiToast.info("That task has already finished.");
            case UNKNOWN -> UiToast.error("No such task — it may have been cleared.");
        };
        return UiPatch.of().toast(toast);
    }

}

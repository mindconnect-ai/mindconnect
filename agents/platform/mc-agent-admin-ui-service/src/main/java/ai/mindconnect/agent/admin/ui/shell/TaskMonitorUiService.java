package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.service.TaskMonitor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * The task manager behind the header's task badge. While it is open the user
 * stream keeps it current, so there is no refresh button and nothing to poll.
 */
@UiEndpoint(name = "TaskMonitor", value = TaskMonitorComponent.OPEN_URL, routes = "ai.mindconnect.agent.admin.ui.route")
public class TaskMonitorUiService {

    private final TaskMonitor monitor;
    private final ScopeSupplier scope;

    public TaskMonitorUiService(TaskMonitor monitor, ScopeSupplier scope) {
        this.monitor = monitor;
        this.scope = scope;
    }

    @UiGet
    public UiPatch open(@UiValue UserId user) {
        return DialogPatch.open(TaskMonitorComponent.DIALOG_ID, "Task queue",
                TaskMonitorComponent.body(monitor.seenBy(monitor.snapshot(), user, scope.namespace()), user.value()));
    }


    /**
     * The caller's own tasks only. The board is not re-sent here: the stream
     * delivers the resulting snapshot to every tab, this one included.
     */
    @UiPost("/{taskId}/cancel")
    public UiPatch cancel(String taskId, @UiValue UserId user) {
        TaskMonitor.CancelResult result = monitor.cancel(taskId, user.value());
        UiToast toast = switch (result) {
            case CANCELLED -> UiToast.success("Cancel requested. A running task stops at its next checkpoint.");
            case ALREADY_FINISHED -> UiToast.info("That task has already finished.");
            case UNKNOWN -> UiToast.error("No such task — it may have been cleared.");
        };
        return UiPatch.of().toast(toast);
    }
}

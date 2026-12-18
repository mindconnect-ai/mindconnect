package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * Admin shell: the task manager dialog behind the header's task badge, and cancelling the caller's
 * own tasks.
 */
@UiEndpoint(name = "TaskMonitor", value = TaskMonitorComponent.OPEN_URL, routes = "ai.mindconnect.agent.admin.ui.route")
public class TaskMonitorUiService {

    private final TaskMonitor monitor;
    private final ManagementRuntime runtime;

    public TaskMonitorUiService(TaskMonitor monitor, ManagementRuntime runtime) {
        this.monitor = monitor;
        this.runtime = runtime;
    }

    @UiGet
    public UiPatch dialog(@UiValue UserId user) {
        return DialogPatch.open(TaskMonitorComponent.DIALOG_ID, "Task queue",
                TaskMonitorComponent.body(monitor.seenBy(monitor.snapshot(), user, runtime.scope().namespace()), user.value()));
    }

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

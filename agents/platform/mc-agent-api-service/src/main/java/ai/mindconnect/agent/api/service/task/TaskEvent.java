package ai.mindconnect.agent.api.service.task;

import ai.mindconnect.agent.session.taskqueue.service.SessionTask;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * A step in the life of a task as the user stream frames it, one type per callback of the queue's
 * {@link ai.mindconnect.taskqueue.TaskListener}: {@code task_submitted}, {@code task_started},
 * {@code task_suspended}, {@code task_woken}, {@code task_state_changed} and {@code task_terminal}.
 * It says which task and how it stands now; whoever wants more reads the task.
 */
public record TaskEvent(String type, String taskId, String status, String sessionId, String parentTaskId) {

    static TaskEvent of(String type, TaskRecord task) {
        return new TaskEvent(type, task.id(), TaskView.statusOf(task),
                SessionTask.of(task).map(SessionTask::sessionId).orElse(null), task.parentTaskId());
    }
}

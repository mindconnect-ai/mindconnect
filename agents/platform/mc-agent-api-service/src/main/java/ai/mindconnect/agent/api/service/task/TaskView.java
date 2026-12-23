package ai.mindconnect.agent.api.service.task;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import ai.mindconnect.agent.session.taskqueue.service.SessionTask;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * A task of the queue as its submitter reads it. The payload stays behind: it holds what was said
 * and what a tool was called with, which the session's messages answer for.
 *
 * @param kind      {@code turn} or {@code tool_call}; absent for a task that is not the runtime's
 * @param status    {@code queued}, {@code running}, {@code suspended}, {@code completed}, {@code failed} or
 *                  {@code cancelled}
 * @param agentName the agent a turn runs
 * @param toolName  the tool a tool call runs
 * @param error     why a failed task failed
 */
public record TaskView(String id, String type, String kind, String status, String sessionId, String parentTaskId,
                       String agentName, String toolName, int attempt, boolean cancelRequested,
                       Instant submittedAt, Instant startedAt, Instant endedAt, String error) {

    public static TaskView of(TaskRecord task) {
        Optional<SessionTask> known = SessionTask.of(task);
        return new TaskView(task.id(), task.type(),
                known.map(sessionTask -> sessionTask.kind().name().toLowerCase(Locale.ROOT)).orElse(null),
                statusOf(task), known.map(SessionTask::sessionId).orElse(null), task.parentTaskId(),
                known.map(SessionTask::agentName).orElse(null), known.map(SessionTask::toolName).orElse(null),
                task.attempt(), task.cancelRequested(), task.submittedAt(), task.startedAt(), task.endedAt(),
                task.failure() == null ? null : task.failure().message());
    }

    static String statusOf(TaskRecord task) {
        return task.status().name().toLowerCase(Locale.ROOT);
    }
}

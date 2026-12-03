package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Closes the calls a stopped turn leaves without a result, with the reason the user sees on their
 * cards, as a task of its own: submitted before the turn is stopped, it waits for the turn's end,
 * and the session's next turn waits for it ({@link TurnTaskMapper#stillAhead}). A stop ends a turn
 * no worker runs inside the queue, where nothing can be written before the next turn is let go;
 * a task the next turn stands behind is what puts the results before anything that turn writes,
 * and keeps them from being lost with the process that stopped the turn.
 */
final class TurnCloseWorker implements TaskWorker {

    static final String TYPE = "turn-close";
    private static final String TURN_ID = "turnId";
    private static final String SESSION_ID = "sessionId";

    private final SessionStore sessionStore;
    private final TaskQueue queue;

    TurnCloseWorker(SessionStore sessionStore, TaskQueue queue) {
        this.sessionStore = sessionStore;
        this.queue = queue;
    }

    /** The id of the task that closes the calls of the turn; one per turn, however often it is stopped. */
    static String taskId(String turnId) {
        return TYPE + "-" + turnId;
    }

    /** The task that closes the calls of the turn {@code turnTask} runs, as whoever submitted that turn. */
    static TaskSubmission submission(TaskRecord turnTask) {
        Map<String, Object> payload = new LinkedHashMap<>(CallerBoundWorker.callerOf(turnTask));
        payload.put(TURN_ID, turnTask.id());
        payload.put(SESSION_ID, turnTask.payload().get(TurnTaskMapper.SESSION_ID));
        return TaskSubmission.of(TYPE, payload).withId(taskId(turnTask.id()));
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        String turnId = (String) taskContext.task().payload().get(TURN_ID);
        SessionId sessionId = SessionId.of((String) taskContext.task().payload().get(SESSION_ID));
        // While the turn has not ended its worker may still write: nobody else writes into a turn that runs.
        if (queue.get(turnId).filter(turn -> !turn.status().terminal()).isPresent()) {
            return TaskOutcome.suspendUntil(turnId);
        }
        // A session deleted meanwhile took its messages along.
        if (sessionStore.find(sessionId).isPresent()) {
            List<TurnMessage> results = TurnHistory.failedResultsForOpenToolCalls(
                    sessionStore.messages(sessionId, TurnId.of(turnId)), "Cancelled by user before the tool finished");
            if (!results.isEmpty()) {
                sessionStore.append(sessionId, results);
            }
        }
        return TaskOutcome.done("");
    }
}

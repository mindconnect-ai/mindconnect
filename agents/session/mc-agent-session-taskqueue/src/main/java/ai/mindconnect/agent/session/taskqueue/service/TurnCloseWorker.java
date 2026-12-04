package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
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
 *
 * <p>Each result says how long its call had run when the turn ended, and is told on the session's
 * stream as every message a turn writes is: whoever shows the turn's calls closes them with what is
 * stored, and has nothing to make up. The turn has ended by then; its end is told by whoever
 * watches its task, a moment before or after these results.
 */
final class TurnCloseWorker implements TaskWorker {

    static final String TYPE = "turn-close";
    private static final String TURN_ID = "turnId";
    private static final String SESSION_ID = "sessionId";

    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final SessionEventHub sessionEventHub;

    TurnCloseWorker(SessionStore sessionStore, TaskQueue queue, TurnTaskMapper turnTaskMapper,
                    SessionEventHub sessionEventHub) {
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.sessionEventHub = sessionEventHub;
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
        Optional<Session> session = sessionStore.find(sessionId);
        if (session.isPresent()) {
            Optional<TaskRecord> turn = queue.get(turnId);
            List<TurnMessage> results = TurnHistory.failedResultsForOpenToolCalls(
                            sessionStore.messages(sessionId, TurnId.of(turnId)), "Cancelled by user before the tool finished")
                    .stream().map(result -> turn.map(ended -> timed(result, ended)).orElse(result)).toList();
            if (!results.isEmpty()) {
                List<TurnMessage> stored = sessionStore.append(sessionId, results);
                turn.ifPresent(ended -> tell(session.get(), ended, stored));
            }
        }
        return TaskOutcome.done("");
    }

    /**
     * The result with how long its call had run when the turn ended ({@code durationMs}, as a call
     * that finished keeps it): from the submission of the task that ran the call to the turn's end.
     * A call that never ran — not started yet, or still asking — has no duration.
     */
    private TurnMessage timed(TurnMessage result, TaskRecord turn) {
        List<TaskRecord> tasks = queue.children(turn.id()).stream()
                .filter(child -> ToolCallWorker.TYPE.equals(child.type())
                        && result.callId().orElseThrow().equals(child.payload().get(ToolCallWorker.CALL_ID)))
                .toList();
        // A call that asked and was answered has two tasks: the one with the answer ran it.
        return tasks.stream().filter(task -> task.payload().containsKey(ToolCallWorker.ANSWER)).findFirst()
                .or(() -> tasks.stream().findFirst())
                .filter(ran -> !ran.state().containsKey(ToolCallWorker.INTERRUPT_KIND)
                        && ran.submittedAt() != null && turn.endedAt() != null)
                .map(ran -> result.with("durationMs",
                        Math.max(0, Duration.between(ran.submittedAt(), turn.endedAt()).toMillis())))
                .orElse(result);
    }

    /** Tells the results as the turn's worker tells what the turn writes, to whoever hears the turn's session. */
    private void tell(Session session, TaskRecord turn, List<TurnMessage> stored) {
        Turn ended = turnTaskMapper.turn(turn);
        SessionEventTranslator sessionEventTranslator = new SessionEventTranslator(sessionEventHub, session, ended,
                turnTaskMapper.withTurnsAbove(turn), ended.parentId());
        stored.forEach(result -> sessionEventTranslator.report(new TurnStreamEvent.MessageWritten(result)));
    }
}

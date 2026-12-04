package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
 * cards, as a task of its own: submitted before the turn is stopped, it waits for the end of the
 * turn and of its calls,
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
        // While the turn or a call of it has not ended, their workers may still write: a call that
        // ends as the turn is stopped has its own result, and gets no second one here.
        Set<String> writing = Stream.concat(queue.get(turnId).stream(), queue.children(turnId).stream())
                .filter(task -> !task.status().terminal()).map(TaskRecord::id).collect(Collectors.toSet());
        if (!writing.isEmpty()) {
            return TaskOutcome.suspendUntil(writing);
        }
        // A session deleted meanwhile took its messages along.
        Optional<Session> session = sessionStore.find(sessionId);
        if (session.isPresent()) {
            Optional<TaskRecord> turn = queue.get(turnId);
            List<TurnMessage> written = sessionStore.messages(sessionId, TurnId.of(turnId));
            List<TurnMessage> results = TurnHistory.failedResultsForOpenToolCalls(written,
                            "Cancelled by user before the tool finished")
                    .stream().map(result -> turn.map(ended -> timed(result, ended, written)).orElse(result)).toList();
            if (!results.isEmpty()) {
                List<TurnMessage> stored = sessionStore.append(sessionId, results);
                turn.ifPresent(ended -> tell(session.get(), ended, stored));
            }
        }
        return TaskOutcome.done("");
    }

    /**
     * The result with how long its call had run when the turn ended ({@code durationMs}, as a call
     * that finished keeps it): from the submission of its task to the turn's end, or from when the
     * task last began to run for a call that had asked somebody first — the time the answer took is
     * no part of it. A call that never ran, or still asked, has no duration.
     *
     * @param written the turn's messages, which say what the call asked and was answered
     */
    private TurnMessage timed(TurnMessage result, TaskRecord turn, List<TurnMessage> written) {
        String callId = result.callId().orElseThrow();
        Optional<TurnMessage> asked = TurnHistory.lastInterruption(written, callId);
        if (asked.filter(question -> question.givenAnswer().isEmpty()).isPresent()) {
            return result;
        }
        return queue.children(turn.id()).stream()
                .filter(child -> ToolCallWorker.TYPE.equals(child.type())
                        && callId.equals(child.payload().get(ToolCallWorker.CALL_ID)))
                .findFirst()
                .filter(ran -> ran.startedAt() != null && turn.endedAt() != null)
                .map(ran -> result.with("durationMs", Math.max(0, Duration.between(
                        asked.isPresent() ? ran.startedAt() : ran.submittedAt(), turn.endedAt()).toMillis())))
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

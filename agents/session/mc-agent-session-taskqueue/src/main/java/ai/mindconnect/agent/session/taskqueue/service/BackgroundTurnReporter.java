package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Tells the caller's session how a sub-agent's turn in the background ended: a task of its own
 * that waits for the turn's task and then says the answer — or that there is none — into the
 * caller's session, under the line that names the sub-agent's session. Into the caller's turn
 * that has not ended, as a steering message; with no such turn, as a turn of its own.
 *
 * <p>A task, and not a listener, so that the report is as durable as the queue: it waits
 * parked, holding no thread, and survives a restart.
 */
final class BackgroundTurnReporter implements TaskWorker {

    static final String TYPE = "background-turn-report";
    private static final String TURN_ID = "turnId";
    private static final String SESSION_NAME = "sessionName";
    private static final String CALLER_SESSION_ID = "callerSessionId";

    private final TaskQueue queue;
    private final DefaultTurnService turnService;

    BackgroundTurnReporter(TaskQueue queue, DefaultTurnService turnService) {
        this.queue = queue;
        this.turnService = turnService;
    }

    /**
     * Waits for the turn and reports its end into the caller's session.
     *
     * @param caller in whose namespace and as whom the report is delivered, see {@link CallerBoundWorker}
     */
    void watch(TurnId turnId, String sessionName, SessionId callerSessionId, Map<String, Object> caller) {
        Map<String, Object> payload = new LinkedHashMap<>(caller);
        payload.put(TURN_ID, turnId.value());
        payload.put(SESSION_NAME, sessionName);
        payload.put(CALLER_SESSION_ID, callerSessionId.value());
        queue.submit(TaskSubmission.of(TYPE, payload).withId(reportOf(turnId)));
    }

    /**
     * The id of the task that reports the turn's end, made from the turn's: whoever asks whether
     * a session still has work underway finds the report of its last turn without a list of its own.
     */
    static String reportOf(TurnId turnId) {
        return TYPE + ":" + turnId.value();
    }

    /** The session a report task reports into; empty for any other task. */
    static Optional<SessionId> callerSessionOf(TaskRecord task) {
        return TYPE.equals(task.type())
                ? Optional.of(SessionId.of((String) task.payload().get(CALLER_SESSION_ID))) : Optional.empty();
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        Map<String, Object> payload = taskContext.task().payload();
        String turnId = (String) payload.get(TURN_ID);
        Optional<TaskRecord> turn = queue.get(turnId);
        if (turn.isPresent() && !turn.get().status().terminal()) {
            return TaskOutcome.suspendUntil(turnId);
        }
        String answer = turn.map(DelegatedCallDispatcher::answerOf)
                .orElse("Error: the agent's turn is gone, its answer with it");
        String report = DelegatedCallDispatcher.SESSION_HEADER.formatted(payload.get(SESSION_NAME)) + "\n\n" + answer;
        SessionId callerSession = callerSessionOf(taskContext.task()).orElseThrow();
        Optional<Turn> running = turnService.findUnfinishedTurn(callerSession);
        if (running.isEmpty()
                || turnService.steer(running.get().id(), List.of(ContentPart.text(report))) == Steering.TURN_NOT_RUNNING) {
            turnService.submit(TurnRequest.text(callerSession, report), TurnListener.NOBODY);
        }
        return TaskOutcome.done(report);
    }
}

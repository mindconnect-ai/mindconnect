package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Rejects a tool approval nobody answered in time, the way a user's rejection does: a task of
 * its own, delayed by the time limit, that hands the turn which asked a rejection saying that
 * nobody answered. A call answered meanwhile has its answer, and the rejection is passed over.
 *
 * <p>Started when the turn parks on the approval ({@link TurnStopReporter}) and withdrawn when the
 * approval is answered ({@link InterruptionAnswerDispatcher}) or its turn ends, so no task waits
 * for a question nobody asks any more. A delayed task, and
 * not a timer in memory, so the limit holds across a restart. Both sides
 * in one class because they are one agreement — what {@link #watch} puts into the task is what
 * {@link #execute} reads.
 */
final class ApprovalTimeLimit implements TaskWorker {

    static final String TYPE = "approval-time-limit";
    private static final String TURN_ID = "turnId";
    private static final String CALL_ID = "callId";
    private static final String LIMIT = "limit";

    private final TaskQueue queue;
    private final Duration limit;
    private final TurnTaskMapper turnTaskMapper;
    private final InterruptionAnswerDispatcher answerDispatcher;

    /**
     * @param limit how long an approval waits; {@link Duration#ZERO} rejects at once, a negative
     *              duration sets no limit
     */
    ApprovalTimeLimit(TaskQueue queue, Duration limit, TurnTaskMapper turnTaskMapper,
                      InterruptionAnswerDispatcher answerDispatcher) {
        this.queue = queue;
        this.limit = limit;
        this.turnTaskMapper = turnTaskMapper;
        this.answerDispatcher = answerDispatcher;
    }

    /**
     * Starts the time limit of an approval the turn of {@code turnTask} waits for, once: the
     * task's id is made from the turn and the call, so starting it again on the next park
     * starts nothing. A root task: as a child of the turn's task it would hold the turn until
     * it ran. Without a limit nothing is started.
     */
    void watch(TaskRecord turnTask, Interruption approval) {
        if (limit.isNegative()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>(CallerBoundWorker.callerOf(turnTask));
        payload.put(TURN_ID, approval.turnId());
        payload.put(CALL_ID, approval.id());
        payload.put(LIMIT, limit.toString());
        queue.submit(TaskSubmission.of(TYPE, payload).after(limit).withId(idOf(approval.turnId(), approval.id())));
    }

    /** Withdraws the time limit of {@code approval}, if it waits. */
    void withdraw(Interruption approval) {
        withdraw(queue, approval.turnId(), approval.id());
    }

    /** Withdraws the time limit of the approval of call {@code callId} of turn {@code turnId}, if it waits. */
    static void withdraw(TaskQueue queue, String turnId, String callId) {
        queue.cancel(idOf(turnId, callId));
    }

    private static String idOf(String turnId, String callId) {
        return TYPE + "/" + turnId + "/" + callId;
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        Map<String, Object> payload = taskContext.task().payload();
        String callId = (String) payload.get(CALL_ID);
        String note = noteFor(Duration.parse((String) payload.get(LIMIT)));
        turnTaskMapper.turn(TurnId.of((String) payload.get(TURN_ID)))
                .filter(turn -> !turn.status().isFinal())
                .ifPresent(turn -> answerDispatcher.timeLimitPassed(turn, callId, note));
        return TaskOutcome.done("");
    }

    /** What the model reads as the rejection's note. */
    private static String noteFor(Duration limit) {
        if (limit.isZero()) {
            return "Nobody answers approval requests here";
        }
        long seconds = limit.toSeconds();
        String within = limit.toMillis() % 1000 != 0 ? plural(limit.toMillis(), "millisecond")
                : seconds % 60 != 0 ? plural(seconds, "second")
                : seconds % 3600 != 0 ? plural(seconds / 60, "minute") : plural(seconds / 3600, "hour");
        return "Nobody answered the approval request within " + within;
    }

    private static String plural(long amount, String unit) {
        return amount + " " + unit + (amount == 1 ? "" : "s");
    }
}

package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Rejects a tool approval nobody answered in time, the way a user's rejection does: a task of
 * its own, delayed by the time limit, that answers the call which asked with a rejection saying
 * that nobody answered. A call answered meanwhile has its answer, and the rejection is not
 * delivered.
 *
 * <p>Withdrawn when the approval is answered or its call is stopped, so no task waits for a
 * question nobody asks any more. A delayed task, and not a timer in memory, so the limit holds across a
 * restart.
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
     * Starts the time limit of what the call of {@code callTask} asks, where that is an approval,
     * once: the task's id is made from the turn and the call, so starting it again starts nothing.
     * A root task: as a child of the call's task it would hold the call's turn until it ran.
     * Without a limit nothing is started.
     */
    void watch(TaskRecord callTask, TurnId turnId, String callId, ToolOutput.Interrupted question) {
        if (limit.isNegative() || !Interruption.TOOL_APPROVAL.equals(question.kind())) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>(CallerBoundWorker.callerOf(callTask));
        payload.put(TURN_ID, turnId.value());
        payload.put(CALL_ID, callId);
        payload.put(LIMIT, limit.toString());
        queue.submit(TaskSubmission.of(TYPE, payload).after(limit).withId(idOf(turnId, callId)));
    }

    /** Withdraws the time limit of the approval of call {@code callId} of turn {@code turnId}, if it waits. */
    static void withdraw(TaskQueue queue, TurnId turnId, String callId) {
        queue.cancel(idOf(turnId, callId));
    }

    private static String idOf(TurnId turnId, String callId) {
        return TYPE + "/" + turnId.value() + "/" + callId;
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        Map<String, Object> payload = taskContext.task().payload();
        String callId = (String) payload.get(CALL_ID);
        String note = noteFor(Duration.parse((String) payload.get(LIMIT)));
        // As somebody's rejection is delivered: one that finds the call answered changes nothing.
        turnTaskMapper.turn(TurnId.of((String) payload.get(TURN_ID)))
                .filter(turn -> answerDispatcher.deliver(turn.id(), InterruptionAnswer.reject(callId, note), true))
                .ifPresent(answerDispatcher::resumed);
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

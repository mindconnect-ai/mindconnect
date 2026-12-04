package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * The loop's tool executor on the task queue: starting a call submits a
 * child task and returns, and the state of a call is the state of its task.
 * A turn therefore never holds a thread while its tools run — it parks, and
 * the queue wakes it.
 *
 * <p>Every call the model asks for becomes a task; whether the tool exists,
 * may run, or hands its call on is decided where the task runs
 * ({@link ToolCallWorker}). What is kept here, in {@link CallDecisionLog},
 * is only what a task cannot hold: that a call waits for an answer from
 * outside, and what the answer was.
 */
final class QueuedToolExecutor implements AgentRoundToolExecutor {

    private final TaskContext taskContext;
    private final CallDecisionLog callDecisionLog;
    private final Turn turn;
    private final Session session;

    QueuedToolExecutor(TaskContext taskContext, CallDecisionLog callDecisionLog, Turn turn, Session session) {
        this.taskContext = taskContext;
        this.callDecisionLog = callDecisionLog;
        this.turn = turn;
        this.session = session;
    }

    @Override
    public void execute(TurnId turnId, SessionId sessionId, ToolCall call) {
        if (callDecisionLog.knows(call.callId()) || childOf(call.callId()).isPresent()) {
            return;     // started or decided before: a call is not started twice
        }
        Optional<TaskRecord> refused = refusedBefore(call);
        if (refused.isPresent()) {
            callDecisionLog.refuse(call.callId(), refused.get().result());
            return;
        }
        startTool(taskContext, turn.id(), session.id(), call, Optional.empty());
    }

    /**
     * The call of this turn with the same tool and arguments whose approval the user refused, once its
     * refusal is the result: the user is not asked twice in one turn for the same call.
     */
    @SuppressWarnings("unchecked")
    private Optional<TaskRecord> refusedBefore(ToolCall call) {
        return taskContext.children().stream()
                .filter(child -> child.status() == TaskStatus.COMPLETED
                        && turn.id().value().equals(child.payload().get(ToolCallWorker.TURN_ID))
                        && child.payload().get(ToolCallWorker.ANSWER) instanceof Map<?, ?> answer
                        && !new InterruptionAnswer("", (Map<String, Object>) answer).approved()
                        && call.tool().equals(ToolCallWorker.call(child.payload()).tool())
                        && call.canonicalArguments().equals(ToolCallWorker.call(child.payload()).canonicalArguments()))
                .findFirst();
    }

    /**
     * Submits the tool call as a child task of the turn's task.
     *
     * @param turnId    the turn that asked for the call, which may be a sub-agent's
     * @param sessionId the session of that turn
     * @param answer what the user said to the call's tool approval, when
     *               the call is run again because of it
     */
    static void startTool(TaskContext taskContext, TurnId turnId, SessionId sessionId, ToolCall call,
                          Optional<InterruptionAnswer> answer) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(CallerBoundWorker.callerOf(taskContext.task()));
        payload.put(ToolCallWorker.TURN_ID, turnId.value());
        payload.put(ToolCallWorker.SESSION_ID, sessionId.value());
        payload.put(ToolCallWorker.CALL_ID, call.callId());
        payload.put(ToolCallWorker.TOOL_NAME, call.toolName());
        payload.put(ToolCallWorker.ARGUMENTS, call.arguments());
        payload.put(ToolCallWorker.TOOL, call.tool());
        answer.ifPresent(given -> payload.put(ToolCallWorker.ANSWER, given.answer()));
        taskContext.submitChild(ToolCallWorker.TYPE, payload);
    }

    @Override
    public ToolResult result(SessionId sessionId, String callId) {
        Optional<String> refusal = callDecisionLog.refusal(callId);
        if (refusal.isPresent()) {
            return new ToolResult.Finished(refusal.get(), true, 0);
        }
        Optional<String> answer = callDecisionLog.resultFromAnswer(callId);
        if (answer.isPresent()) {
            return new ToolResult.Finished(answer.get(), false, 0);
        }
        if (callDecisionLog.isInterrupted(callId)) {
            return new ToolResult.Running();
        }
        return childOf(callId).map(child -> resultOf(callId, child))
                .orElseGet(() -> new ToolResult.Lost("no task was ever started for the call"));
    }

    @SuppressWarnings("unchecked")
    private ToolResult resultOf(String callId, TaskRecord child) {
        if (child.state().containsKey(ToolCallWorker.INTERRUPT_KIND)
                && (child.status() == TaskStatus.COMPLETED || child.status() == TaskStatus.RUNNING)) {
            // The call asked instead of answering: from here on it waits for
            // an answer from outside, not for a task. It says so before its task ends,
            // and wakes the turn with it: the turn may look while the task is still ending.
            // The turn's call tasks stand in the order they were submitted, which is the order of the calls.
            callDecisionLog.interrupt(
                    ToolCallWorker.call(child.payload()),
                    (String) child.state().get(ToolCallWorker.INTERRUPT_KIND),
                    (Map<String, Object>) child.state().get(ToolCallWorker.INTERRUPT_DETAILS),
                    taskContext.children().stream().map(TaskRecord::id).toList().indexOf(child.id()));
            return new ToolResult.Running();
        }
        return switch (child.status()) {
            case QUEUED, RUNNING, SUSPENDED -> new ToolResult.Running();
            case FAILED -> new ToolResult.Finished("Error: " + child.failure().message(), true, durationOf(child));
            case CANCELLED -> new ToolResult.Lost("the call was cancelled");
            case COMPLETED -> new ToolResult.Finished(child.result(),
                    Boolean.TRUE.equals(child.state().get(ToolCallWorker.FAILED)), durationOf(child));
        };
    }

    /**
     * How long the call took, from its task's submission to its end — a call that waits for a
     * sub-agent is suspended in between and claimed anew, so the last start would leave the wait
     * out. Kept with the result, so a tool card drawn from the history says what the live one
     * said; 0 when the task does not tell.
     */
    static long durationOf(TaskRecord child) {
        if (child.submittedAt() == null || child.endedAt() == null) {
            return 0;
        }
        return Math.max(0, java.time.Duration.between(child.submittedAt(), child.endedAt()).toMillis());
    }

    /**
     * The task that runs this call. A call that was interrupted for an
     * approval and answered has two — the one that asked and the one that
     * runs with the answer — and the later one speaks for the call.
     */
    private Optional<TaskRecord> childOf(String callId) {
        List<TaskRecord> tasks = taskContext.children().stream()
                .filter(child -> callId.equals(child.payload().get(ToolCallWorker.CALL_ID)))
                .toList();
        return tasks.stream().filter(task -> task.payload().containsKey(ToolCallWorker.ANSWER)).findFirst()
                .or(() -> tasks.stream().findFirst());
    }

    @Override
    public List<Interruption> waitingInterruptions(TurnId turnId) {
        return callDecisionLog.interruptions(turn.id(), session.id());
    }

    @Override
    public void cancel(TurnId turnId) {
        // Cancelling the turn's task cancels its children: the queue walks the tree.
    }
}

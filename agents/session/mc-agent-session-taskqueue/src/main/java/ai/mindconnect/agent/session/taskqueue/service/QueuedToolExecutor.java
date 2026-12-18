package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * The loop's tool executor on the task queue: starting a call submits a
 * child task and returns. A turn therefore never holds a thread while its
 * tools run — it parks, and the queue wakes it.
 *
 * <p>Every call the model asks for becomes a task; whether the tool exists,
 * may run, has to ask or hands its call on is decided where the task runs
 * ({@link ToolCallWorker}), which reads how the call stands from the session's
 * messages then and tells its own listener what the call asks and ends with.
 * An answer wakes the call's task itself, so a call is handed on here once. A
 * call whose task ended without a result is lost, and the round says so in
 * its place.
 *
 * <p>One executor serves one execution of its turn, and looks once at how the
 * calls stand: the tasks first, the turn's messages after — a task that has
 * ended wrote its result before, so the messages read after it hold it — and
 * anew only after it started a call.
 */
final class QueuedToolExecutor implements AgentRoundToolExecutor {

    private final TaskContext taskContext;
    private final SessionStore sessionStore;
    private final Turn turn;
    /** The tasks of the turn's calls as they stood at the look; {@code null} before it and after a call was started. */
    private List<TaskRecord> calls;
    /** The turn's messages, read after {@link #calls} and only once one of them had ended; {@code null} until then. */
    private List<TurnMessage> written;

    QueuedToolExecutor(TaskContext taskContext, SessionStore sessionStore, Turn turn) {
        this.taskContext = taskContext;
        this.sessionStore = sessionStore;
        this.turn = turn;
    }

    /** Submits the tool call as a child task of the turn's task; a call started before is not started twice. */
    @Override
    public void execute(TurnId turnId, SessionId sessionId, ToolCall call, ToolCallState.GoesOn state,
                        ToolCallListener listener) {
        if (taskOf(taskContext.children(), call.callId()).isPresent()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(CallerBoundWorker.callerOf(taskContext.task()));
        payload.put(ToolCallWorker.TURN_ID, turn.id().value());
        payload.put(ToolCallWorker.SESSION_ID, turn.sessionId().value());
        payload.put(ToolCallWorker.CALL_ID, call.callId());
        payload.put(ToolCallWorker.TOOL_NAME, call.toolName());
        payload.put(ToolCallWorker.ARGUMENTS, call.arguments());
        payload.put(ToolCallWorker.TOOL, call.tool());
        taskContext.submitChild(ToolCallWorker.TYPE, payload);
        calls = null;
    }

    @Override
    public Optional<String> lost(String callId) {
        if (calls == null) {
            calls = taskContext.children();
            written = null;
        }
        Optional<TaskRecord> child = taskOf(calls, callId);
        if (child.isEmpty()) {
            return Optional.of("no task was ever started for the call");
        }
        if (!child.get().status().terminal() || TurnHistory.resultOf(written(), callId).isPresent()) {
            // The task writes the result: it is among the messages the turn reads next, or will be.
            return Optional.empty();
        }
        return Optional.of(child.get().status() == TaskStatus.FAILED
                ? "its task failed: " + child.get().failure().message()
                : child.get().status() == TaskStatus.CANCELLED ? "the call was cancelled"
                : "its task ended without a result");
    }

    private List<TurnMessage> written() {
        if (written == null) {
            written = sessionStore.findMessages(turn.sessionId(), turn.id());
        }
        return written;
    }

    private static Optional<TaskRecord> taskOf(List<TaskRecord> calls, String callId) {
        return calls.stream()
                .filter(child -> callId.equals(child.payload().get(ToolCallWorker.CALL_ID)))
                .findFirst();
    }

    @Override
    public void cancel(TurnId turnId) {
        // Cancelling the turn's task cancels its children: the queue walks the tree.
    }
}

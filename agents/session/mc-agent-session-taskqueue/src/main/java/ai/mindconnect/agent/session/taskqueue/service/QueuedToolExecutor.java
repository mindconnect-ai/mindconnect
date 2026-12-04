package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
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
 * ({@link ToolCallWorker}), which writes the call's result into the session
 * itself. So no result is handed to the round here: a call reads as running
 * until the turn reads its messages again and finds the result there. Only a
 * call whose task ended without writing one is lost, and the round says so in
 * its place.
 */
final class QueuedToolExecutor implements AgentRoundToolExecutor {

    private final TaskContext taskContext;
    private final SessionStore sessionStore;
    private final Turn turn;

    QueuedToolExecutor(TaskContext taskContext, SessionStore sessionStore, Turn turn) {
        this.taskContext = taskContext;
        this.sessionStore = sessionStore;
        this.turn = turn;
    }

    /** Submits the tool call as a child task of the turn's task; a call started before is not started twice. */
    @Override
    public void execute(TurnId turnId, SessionId sessionId, ToolCall call) {
        if (childOf(call.callId()).isPresent()) {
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
    }

    @Override
    public ToolResult result(SessionId sessionId, String callId) {
        Optional<TaskRecord> child = childOf(callId);
        if (child.isEmpty()) {
            return new ToolResult.Lost("no task was ever started for the call");
        }
        if (!child.get().status().terminal() || ToolCallWorker.resultOf(
                sessionStore.messages(turn.sessionId(), turn.id()), callId).isPresent()) {
            // The task writes the result: it is among the messages the turn reads next, or will be.
            return new ToolResult.Running();
        }
        return new ToolResult.Lost(child.get().status() == TaskStatus.FAILED
                ? "its task failed: " + child.get().failure().message()
                : child.get().status() == TaskStatus.CANCELLED ? "the call was cancelled"
                : "its task ended without a result");
    }

    private Optional<TaskRecord> childOf(String callId) {
        List<TaskRecord> children = taskContext.children();
        return children.stream()
                .filter(child -> callId.equals(child.payload().get(ToolCallWorker.CALL_ID)))
                .findFirst();
    }

    @Override
    public void cancel(TurnId turnId) {
        // Cancelling the turn's task cancels its children: the queue walks the tree.
    }
}

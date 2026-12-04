package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Closes the calls a turn that was stopped, or failed, leaves without a result, with the reason the
 * user sees on their cards, as a task of its own: submitted before the turn ends, it waits for the
 * end of the turn and of its calls, and the session's next turn waits for it
 * ({@link TurnTaskMapper#stillAhead}). A stop ends a turn no worker runs inside the queue, where
 * nothing can be written before the next turn is let go; a task the next turn stands behind is what
 * puts the results before anything that turn writes, and keeps them from being lost with the
 * process that stopped the turn.
 *
 * <p>Each result is the call's, handed to the {@link ToolCallListener} as a call's own task hands
 * its result: stored with how long the call had run ({@link ToolCallWorker#ran}) and told as every
 * result is, so whoever shows the turn's calls closes them with what is stored and has nothing to
 * make up. The turn has ended by then; its end is told by whoever watches its task, a moment before
 * or after these results. The time limits of the approvals the turn still asked for go with it.
 * A turn the queue has forgotten by then is closed by nobody: a model reads its calls as without
 * a result.
 */
final class TurnCloseWorker implements TaskWorker {

    static final String TYPE = "turn-close";
    private static final String TURN_ID = "turnId";
    private static final String SESSION_ID = "sessionId";

    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final ToolCallListener toolCallListener;

    TurnCloseWorker(SessionStore sessionStore, TaskQueue queue, TurnTaskMapper turnTaskMapper,
                    ToolCallListener toolCallListener) {
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.toolCallListener = toolCallListener;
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
        List<TaskRecord> calls = queue.children(turnId);
        Set<String> writing = Stream.concat(queue.get(turnId).stream(), calls.stream())
                .filter(task -> !task.status().terminal()).map(TaskRecord::id).collect(Collectors.toSet());
        if (!writing.isEmpty()) {
            return TaskOutcome.suspendUntil(writing);
        }
        // A session deleted meanwhile took its messages along.
        Optional<Session> session = sessionStore.find(sessionId);
        Optional<Turn> turn = queue.get(turnId).map(turnTaskMapper::turn);
        if (session.isPresent() && turn.isPresent()) {
            List<TurnMessage> written = sessionStore.messages(sessionId, turn.get().id());
            AgentContext caller = new AgentContext(session.get(), turn.get().agent(), turn.get().id());
            ToolOutput.Completed closed = new ToolOutput.Completed(reasonOf(turn.get()), true);
            for (ToolCall call : TurnHistory.openToolCalls(written)) {
                toolCallListener.ended(caller, call, closed, calls.stream()
                        .filter(task -> call.callId().equals(task.payload().get(ToolCallWorker.CALL_ID))).findFirst()
                        .flatMap(task -> ToolCallWorker.ran(task.startedAt(), task.state(), task.endedAt())));
            }
            written.stream()
                    .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION
                            && message.interruptionAnswer().isEmpty())
                    .forEach(question -> ApprovalTimeLimit.withdraw(queue, question.id()));
        }
        return TaskOutcome.done("");
    }

    /** What the cards of the turn's open calls say: that the turn failed, and how, or that it was stopped. */
    private static String reasonOf(Turn turn) {
        return turn.failure().map(failure -> "The turn failed before the tool finished: " + failure.message())
                .orElse("Cancelled by user before the tool finished");
    }
}

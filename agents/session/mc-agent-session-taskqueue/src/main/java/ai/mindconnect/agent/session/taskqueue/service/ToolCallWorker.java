package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs one tool call as a task of its own, a child of its turn's task. The
 * payload is data — which turn, which tool, which arguments — and the tool
 * is looked up when the task runs, so the call can run on another worker
 * than the turn that asked for it.
 *
 * <p>What becomes of the call the task tells its {@link ToolCallListener}, which keeps it in the
 * turn's session, and the task decides nothing from what it remembers: every execution first
 * waits for the sub-agents the call was handed to, if any still work, and then reads how the
 * call stands from the turn's messages, as a bare loop reads it ({@link TurnHistory#stateOf}).
 * Its state holds only where to look — that the call may ask ({@link #ASKS}), and for a call
 * handed to sub-agents who they are and since when it runs. A call that has its result is over.
 * A call that has to ask somebody tells its question and parks until it is woken; woken, it
 * finds the answer on the question — an approval runs the call, a rejection or any other answer
 * is the call's result — or parks again while there is none. Every other call runs, and its
 * output is the result the task tells before it ends: a failed output is no failed task, the
 * model reads the error and the turn goes on. A call the tool hands to other agents keeps its
 * task open until their answers are its result. A call the user refused before in the same
 * turn is not asked about again: the refusal is its result at once. A task told to stop tells
 * nothing more of its call.
 */
final class ToolCallWorker implements TaskWorker {

    static final String TYPE = "tool-call";
    static final String TURN_ID = "turnId";
    static final String SESSION_ID = "sessionId";
    static final String CALL_ID = "callId";
    static final String TOOL_NAME = "toolName";
    /** In the payload: the tool the called name stands for. */
    static final String TOOL = "tool";
    static final String ARGUMENTS = "arguments";
    /**
     * In the state, while the call may wait for an answer: set before its question is told, gone once
     * it runs on. It says only where a question may be — whether one is open the messages say — so
     * that whoever reads how a turn stands reads its messages for no other call.
     */
    static final String ASKS = "asks";

    /**
     * In the state of a call handed to sub-agents: since when the call runs, which their work is
     * part of ({@link #ran}).
     */
    static final String RAN_SINCE = "ranSince";

    /**
     * How the task of a call ends that was told to stop while it ran: it tells nothing of the call,
     * which is closed with the turn's other open calls once all of them have ended ({@link TurnCloseWorker}).
     */
    private static final TaskOutcome STOPPED = TaskOutcome.done("stopped");

    private final SessionStore sessionStore;
    private final SessionToolRunner toolRunner;
    private final TurnTaskMapper turnTaskMapper;
    private final DelegatedCallDispatcher delegatedCallDispatcher;
    private final ToolCallListener toolCallListener;
    private final ApprovalTimeLimit approvalTimeLimit;

    /** One execution of the task: the call and where it was made. */
    record Execution(TaskContext taskContext, AgentContext caller, ToolCall call) {
    }

    ToolCallWorker(SessionStore sessionStore, SessionToolResolver sessionToolResolver, HookRunner hookRunner,
                   TurnTaskMapper turnTaskMapper, DelegatedCallDispatcher delegatedCallDispatcher,
                   ToolCallListener toolCallListener, ApprovalTimeLimit approvalTimeLimit) {
        this.sessionStore = sessionStore;
        this.toolRunner = new SessionToolRunner(sessionToolResolver, hookRunner);
        this.turnTaskMapper = turnTaskMapper;
        this.delegatedCallDispatcher = delegatedCallDispatcher;
        this.toolCallListener = toolCallListener;
        this.approvalTimeLimit = approvalTimeLimit;
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        if (taskContext.cancelRequested()) {
            return STOPPED;
        }
        if (delegatedCallDispatcher.waitsForSubAgents(taskContext)) {
            return TaskOutcome.suspendUntilChildren();
        }
        Map<String, Object> payload = taskContext.task().payload();
        Session session = sessionStore.findById(SessionId.of((String) payload.get(SESSION_ID))).orElseThrow();
        TurnId turnId = TurnId.of((String) payload.get(TURN_ID));
        ToolCall call = call(payload);
        return switch (TurnHistory.stateOf(sessionStore.findMessages(session.id(), turnId), call)) {
            // Run again after it wrote its result: the call is over, and nothing is run or written twice.
            case ToolCallState.Over over -> ended(over.result().failed());
            // Woken for nothing: the question is still open.
            case ToolCallState.Waits waits -> awaitsAnswer(taskContext, waits.question());
            case ToolCallState.Ends ends ->
                    finished(goingOn(taskContext, session, turnId, call), ends.output(), Optional.empty());
            // Handed to sub-agents, their answers are its result. Else it runs, with the approval it was given.
            case ToolCallState.Runs runs -> {
                Execution execution = goingOn(taskContext, session, turnId, call);
                yield delegatedCallDispatcher.delegatedResult(taskContext)
                        .map(delegated -> finished(execution, delegated))
                        .orElseGet(() -> run(execution, runs.approval()));
            }
        };
    }

    /** The execution of a call that goes on: what it asked, if it asked, has its answer, and it asks no more. */
    private Execution goingOn(TaskContext taskContext, Session session, TurnId turnId, ToolCall call) {
        if (taskContext.state().containsKey(ASKS)) {
            taskContext.updateState(Map.of());
        }
        return new Execution(taskContext,
                new AgentContext(session, turnTaskMapper.agent(turnId).orElseThrow(), turnId), call);
    }

    /**
     * Runs the call, its hooks around the tool, and goes on as its output says.
     *
     * @param answer the answer that approved the call, when it asked for a tool approval
     */
    private TaskOutcome run(Execution execution, Optional<InterruptionAnswer> answer) {
        return switch (toolRunner.run(execution.caller(), execution.call(), answer)) {
            case ToolOutput.Completed completed -> finished(execution, completed);
            case ToolOutput.Interrupted interrupted -> asks(execution, interrupted);
            case ToolOutput.Delegated handedOn -> delegatedCallDispatcher
                    .delegate(handedOn, execution)
                    .map(result -> finished(execution, result))
                    .orElseGet(TaskOutcome::suspendUntilChildren);
        };
    }

    /**
     * The call cannot go on by itself: its question is told, and the task parks until somebody's
     * answer wakes it.
     */
    private TaskOutcome asks(Execution execution, ToolOutput.Interrupted question) {
        if (execution.taskContext().cancelRequested()) {
            return STOPPED;
        }
        execution.taskContext().updateState(Map.of(ASKS, true));
        toolCallListener.onAsked(execution.caller().turnId(), execution.caller().session().id(), execution.call(), question);
        // The question as it is kept, which its time limit is named by and the answer is written onto.
        return TurnHistory.lastInterruption(
                        sessionStore.findMessages(execution.caller().session().id(), execution.caller().turnId()),
                        execution.call().callId())
                .map(kept -> awaitsAnswer(execution.taskContext(), kept))
                .orElseGet(TaskOutcome::suspendUntilNotified);
    }

    /**
     * The call waits for the answer to the question it asked last, which has none: the task parks
     * until it is woken. An approval nobody answers is rejected when its time limit passes; the
     * limit is the question's, so it is started for every question the call asks, and started
     * here it is also there for a question whose task died right after asking.
     */
    private TaskOutcome awaitsAnswer(TaskContext taskContext, TurnMessage question) {
        approvalTimeLimit.watch(taskContext.task(), question);
        return TaskOutcome.suspendUntilNotified();
    }

    /** The call ran and is over: its result says how long it ran ({@link #ran}). */
    private TaskOutcome finished(Execution execution, ToolOutput.Completed output) {
        TaskContext taskContext = execution.taskContext();
        return finished(execution, output, ran(taskContext.task().startedAt(), taskContext.state(), Instant.now()));
    }

    /** The call is over: its result is told before the task ends, with how long the call ran if it did. */
    private TaskOutcome finished(Execution execution, ToolOutput.Completed output, Optional<Duration> ran) {
        if (execution.taskContext().cancelRequested()) {
            return STOPPED;
        }
        toolCallListener.onEnded(execution.caller().turnId(), execution.caller().session().id(), execution.call(), output,
                ran);
        return ended(output.failed());
    }

    /**
     * How long the call of a task ran until {@code until}, the one rule for every result
     * ({@link TurnMessage#withDuration}): from when its task last began to run, since a task that
     * was woken with an answer begins anew and the time somebody took to answer is none of the
     * call's; for a call handed to sub-agents from when the execution began that handed it on,
     * their work being the call's ({@link #RAN_SINCE}). Empty for a call that waits for an answer
     * ({@link #ASKS}) and for one whose task never began to run.
     *
     * @param startedAt when the call's task last began to run; {@code null} for one that never did
     * @param state     the task's state as it stands
     */
    static Optional<Duration> ran(Instant startedAt, Map<String, Object> state, Instant until) {
        if (state.containsKey(ASKS)) {
            return Optional.empty();
        }
        Instant since = state.get(RAN_SINCE) instanceof String kept ? Instant.parse(kept) : startedAt;
        return Optional.ofNullable(since).map(from -> Duration.between(from, until));
    }

    /** The task's own result is a word for whoever looks at the queue; the call's result is in the session. */
    private static TaskOutcome ended(boolean failed) {
        return TaskOutcome.done(failed ? "failed" : "ok");
    }

    /** The call a tool call task's payload carries ({@link QueuedToolExecutor#execute}). */
    @SuppressWarnings("unchecked")
    static ToolCall call(Map<String, Object> payload) {
        return new ToolCall((String) payload.get(CALL_ID), (String) payload.get(TOOL_NAME),
                (Map<String, Object>) payload.get(ARGUMENTS), (String) payload.get(TOOL));
    }
}

package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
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
 * waits for the sub-agents the call was handed to, if any still work, and then reads the turn's
 * messages. Its state holds only where to look — that the call may ask ({@link #ASKS}), and for
 * a call handed to sub-agents who they are and since when it runs. A call
 * that has its result there is over. A call that has to ask somebody tells its question and parks
 * until it is woken; woken, it finds the answer on the question — an approval runs the call or
 * refuses it, any other answer is the call's result — or parks again while there is none. Every
 * other call runs, and its output is the result the task tells before it ends: a failed output is
 * no failed task, the model reads the error and the turn goes on. A call the tool hands to other
 * agents keeps its task open until their answers are its result. A call the user refused before
 * in the same turn — the same tool with the same arguments — is not asked about again: the
 * refusal is its result at once. A task told to stop tells nothing more of its call.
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
    private final SessionToolResolver sessionToolResolver;
    private final HookRunner hookRunner;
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
        this.sessionToolResolver = sessionToolResolver;
        this.hookRunner = hookRunner;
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
        Session session = sessionStore.find(SessionId.of((String) payload.get(SESSION_ID))).orElseThrow();
        TurnId turnId = TurnId.of((String) payload.get(TURN_ID));
        ToolCall call = call(payload);
        List<TurnMessage> written = sessionStore.messages(session.id(), turnId);
        Optional<TurnMessage> result = resultOf(written, call.callId());
        if (result.isPresent()) {
            // Run again after it wrote its result: the call is over, and nothing is run or written twice.
            return ended(result.get().failed());
        }
        Execution execution = new Execution(taskContext,
                new AgentContext(session, turnTaskMapper.turn(turnId).orElseThrow().agent(), turnId), call);
        Optional<ToolOutput.Completed> delegated = delegatedCallDispatcher.delegatedResult(taskContext);
        if (delegated.isPresent()) {
            return finished(execution, delegated.get());
        }
        Optional<TurnMessage> asked = TurnHistory.lastInterruption(written, call.callId());
        if (asked.isEmpty()) {
            return TurnHistory.refusalOf(written, call)
                    .map(refusal -> finished(execution, new ToolOutput.Completed(refusal.refusal(), true)))
                    .orElseGet(() -> run(execution, Optional.empty()));
        }
        Optional<InterruptionAnswer> answer = asked.get().interruptionAnswer();
        if (answer.isEmpty()) {
            return awaitsAnswer(taskContext, asked.get());   // woken for nothing: the question is still open
        }
        taskContext.updateState(Map.of());
        // What an approval's answer means is for the hook that asked; any other answer is the call's result.
        return answer.get().decidesApproval()
                ? run(execution, answer)
                : finished(execution, new ToolOutput.Completed(answer.get().text().orElse(""), false));
    }

    /**
     * Runs the hooks and the tool.
     *
     * @param answer what was answered to the call's tool approval, when it asked for one
     */
    private TaskOutcome run(Execution execution, Optional<InterruptionAnswer> answer) {
        ToolOutput output = hookRunner.run(SessionHook.TOOL_CALL,
                new ToolInvocation(execution.caller(), execution.call(), answer),
                invocation -> run(invocation.call(), invocation.context()));
        return switch (output) {
            case ToolOutput.Completed completed -> finished(execution, completed);
            case ToolOutput.Interrupted interrupted -> asks(execution, interrupted);
            case ToolOutput.Delegated handedOn -> delegatedCallDispatcher
                    .delegate(handedOn, execution)
                    .map(result -> finished(execution, result))
                    .orElseGet(TaskOutcome::suspendUntilChildren);
        };
    }

    private ToolOutput run(ToolCall call, AgentContext context) {
        Optional<Tool> tool = sessionToolResolver.forSession(context.agent(), context.session()).resolve(call.toolName());
        if (tool.isEmpty()) {
            return ToolOutput.failed("Error: there is no tool named " + call.toolName());
        }
        try {
            return tool.get().execute(call);
        } catch (RuntimeException e) {
            // A tool that throws must not take the turn with it: the model reads the error and decides.
            return ToolOutput.failed("Error: " + e.getMessage());
        }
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
        toolCallListener.asked(execution.caller(), execution.call(), question);
        // The question as it is kept, which its time limit is named by and the answer is written onto.
        return TurnHistory.lastInterruption(
                        sessionStore.messages(execution.caller().session().id(), execution.caller().turnId()),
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

    /** The call is over: its result is told before the task ends, with how long the call ran ({@link #ran}). */
    private TaskOutcome finished(Execution execution, ToolOutput.Completed output) {
        TaskContext taskContext = execution.taskContext();
        if (taskContext.cancelRequested()) {
            return STOPPED;
        }
        toolCallListener.ended(execution.caller(), execution.call(), output,
                ran(taskContext.task().startedAt(), taskContext.state(), Instant.now()));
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

    /** The result the call has among the turn's messages; empty while it has none. */
    static Optional<TurnMessage> resultOf(List<TurnMessage> written, String callId) {
        return written.stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT
                        && message.callId().filter(callId::equals).isPresent())
                .findFirst();
    }

    /** The call a tool call task's payload carries ({@link QueuedToolExecutor#execute}). */
    @SuppressWarnings("unchecked")
    static ToolCall call(Map<String, Object> payload) {
        return new ToolCall((String) payload.get(CALL_ID), (String) payload.get(TOOL_NAME),
                (Map<String, Object>) payload.get(ARGUMENTS), (String) payload.get(TOOL));
    }
}

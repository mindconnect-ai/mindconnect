package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs one tool call as a task of its own, a child of its turn's task. The
 * payload is data — which turn, which tool, which arguments — and the tool
 * is looked up when the task runs, so the call can run on another worker
 * than the turn that asked for it.
 *
 * <p>The output is the task's result. A failed output is no failed task:
 * the model reads the error and the turn goes on. A call that interrupts
 * completes its task too, leaves the interruption in its state for the
 * turn to pick up and wakes the turn to it: a turn parks until all of its
 * calls have ended, and a question does not wait for the calls beside it.
 * A call the tool hands to other agents keeps its task
 * open until their answers become its result.
 */
final class ToolCallWorker implements TaskWorker {

    static final String TYPE = "tool-call";
    static final String TURN_ID = "turnId";
    static final String SESSION_ID = "sessionId";
    static final String CALL_ID = "callId";
    static final String TOOL_NAME = "toolName";
    /** In the payload: the tool the called name stands for; a task queued before has none and stands for its name. */
    static final String TOOL = "tool";
    static final String ARGUMENTS = "arguments";
    static final String ANSWER = "answer";
    static final String FAILED = "failed";
    static final String INTERRUPT_KIND = "interruptKind";
    static final String INTERRUPT_DETAILS = "interruptDetails";
    /** The kind of the message a call that asks sends its turn. */
    static final String CALL_ASKED = "call-asked";

    private final SessionStore sessionStore;
    private final SessionToolResolver sessionToolResolver;
    private final HookRunner hookRunner;
    private final TurnTaskMapper turnTaskMapper;
    private final DelegatedCallDispatcher delegatedCallDispatcher;

    ToolCallWorker(SessionStore sessionStore, SessionToolResolver sessionToolResolver, HookRunner hookRunner, TurnTaskMapper turnTaskMapper,
                   DelegatedCallDispatcher delegatedCallDispatcher) {
        this.sessionStore = sessionStore;
        this.sessionToolResolver = sessionToolResolver;
        this.hookRunner = hookRunner;
        this.turnTaskMapper = turnTaskMapper;
        this.delegatedCallDispatcher = delegatedCallDispatcher;
    }

    @Override
    @SuppressWarnings("unchecked")
    public TaskOutcome execute(TaskContext taskContext) {
        List<TaskRecord> delegated = taskContext.children();
        if (!delegated.isEmpty()) {
            return delegatedCallDispatcher.delegatedResult(taskContext, delegated);
        }
        Map<String, Object> payload = taskContext.task().payload();
        Session session = sessionStore.find(SessionId.of((String) payload.get(SESSION_ID))).orElseThrow();
        TurnId turnId = TurnId.of((String) payload.get(TURN_ID));
        ToolCall call = call(payload);
        Optional<InterruptionAnswer> answer = Optional.ofNullable((Map<String, Object>) payload.get(ANSWER))
                .map(given -> new InterruptionAnswer(call.callId(), given));
        Turn turn = turnTaskMapper.turn(turnId).orElseThrow();
        AgentContext caller = new AgentContext(session, turn.agent(), turnId);
        ToolOutput output = hookRunner.run(SessionHook.TOOL_CALL, new ToolInvocation(caller, call, answer),
                invocation -> run(invocation.call(), invocation.context()));
        return switch (output) {
            case ToolOutput.Completed completed -> {
                if (completed.failed()) {
                    taskContext.updateState(Map.of(FAILED, true));
                }
                yield TaskOutcome.done(completed.text());
            }
            case ToolOutput.Interrupted interrupted -> {
                taskContext.updateState(Map.of(INTERRUPT_KIND, interrupted.kind(),
                        INTERRUPT_DETAILS, interrupted.details()));
                taskContext.notifyParent(Map.of(TurnWorker.KIND, CALL_ASKED));
                yield TaskOutcome.done("");
            }
            case ToolOutput.Delegated handedOn ->
                    delegatedCallDispatcher.delegate(taskContext, handedOn, call.callId(), caller);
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

    /** The call a tool call task's payload carries ({@link QueuedToolExecutor#startTool}). */
    @SuppressWarnings("unchecked")
    static ToolCall call(Map<String, Object> payload) {
        return new ToolCall((String) payload.get(CALL_ID), (String) payload.get(TOOL_NAME),
                (Map<String, Object>) payload.get(ARGUMENTS), (String) payload.get(TOOL));
    }
}

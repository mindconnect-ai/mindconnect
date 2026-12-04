package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.AnswerHookAdvisor;
import ai.mindconnect.agent.session.service.HookedModelGateway;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.agent.session.service.InstructionRenderer;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.agent.session.service.StoredTurnJournal;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs a turn as a task. One execution turns the agent loop as far as it
 * goes; when the loop stops to wait, the task parks — holding no thread —
 * and the queue wakes it: when its tool calls and sub-agents are done, or
 * when a message arrives — a call of its own that asks ({@link ToolCallWorker#CALL_ASKED}),
 * the caller's answer to one. A turn that is interrupted parks the same way,
 * on the calls that still run or, with none left, until it is answered.
 *
 * <p>The task is the turn's only record ({@link TurnTaskMapper}). What the
 * turn has said is in the session; what it has decided about its calls is
 * in the task's state ({@link CallDecisionLog}); everything else is looked up
 * again on every wake, so a turn can go on wherever a worker picks it up.
 */
final class TurnWorker implements TaskWorker {

    private static final Logger log = LoggerFactory.getLogger(TurnWorker.class);

    static final String KIND = "kind";
    /** A notification from the caller: an answer to an interruption. */
    private static final String INTERRUPTION_ANSWER = "interruption-answer";
    /** In an answer: it is the approval time limit's rejection, not somebody's. */
    private static final String TIMED_OUT = "timedOut";

    private final SessionStore sessionStore;
    private final SessionToolResolver sessionToolResolver;
    private final Function<AgentContext, ModelGateway> turnModel;
    private final HookRunner hookRunner;
    private final SessionEventHub sessionEventHub;
    private final TurnTaskMapper turnTaskMapper;
    private final InstructionRenderer instructionRenderer;

    /** @param turnModel the model a turn asks, with the session's hooks around it ({@link HookedModelGateway}) */
    TurnWorker(SessionStore sessionStore, SessionToolResolver sessionToolResolver,
               Function<AgentContext, ModelGateway> turnModel, HookRunner hookRunner,
               SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper, InstructionRenderer instructionRenderer) {
        this.sessionStore = sessionStore;
        this.sessionToolResolver = sessionToolResolver;
        this.turnModel = turnModel;
        this.hookRunner = hookRunner;
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
        this.instructionRenderer = instructionRenderer;
    }

    /** The caller's answer to an interruption, as a message to the task of the turn that asked. */
    static TaskNotification interruptionAnswer(InterruptionAnswer answer) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KIND, INTERRUPTION_ANSWER);
        payload.put("interruptionId", answer.interruptionId());
        payload.put("answer", answer.answer());
        return TaskNotification.from("caller", payload);
    }

    /** The approval time limit's rejection of a call nobody answered, as a message to the turn that asked. */
    static TaskNotification timeLimitPassed(String callId, String note) {
        Map<String, Object> payload = new LinkedHashMap<>(
                interruptionAnswer(InterruptionAnswer.reject(callId, note)).payload());
        payload.put(TIMED_OUT, true);
        return TaskNotification.from(ApprovalTimeLimit.TYPE, payload);
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) {
        // One turn of a session at a time: this one stands behind the turn
        // submitted before it and is woken when that one has ended.
        var ahead = turnTaskMapper.stillAhead(taskContext.task());
        if (ahead.isPresent()) {
            return TaskOutcome.suspendUntil(ahead.get());
        }
        Turn turn = turnTaskMapper.turn(taskContext.task());
        TurnId turnId = turn.id();
        Session session = sessionStore.find(turn.sessionId()).orElseThrow();
        CallDecisionLog callDecisionLog = CallDecisionLog.fromState(taskContext.task().state().get(TurnTaskMapper.DECISIONS));
        SessionEventTranslator sessionEventTranslator =
                new SessionEventTranslator(sessionEventHub, session, turn, turnTaskMapper.withTurnsAbove(taskContext.task()),
                        turn.parentId().or(() -> startedBy(taskContext)));

        AgentContext agentContext = new AgentContext(session, turn.agent(), turnId);
        AgentLoop loop = new DefaultAgentLoop(
                new DefaultAgentRound(
                        turnModel.apply(agentContext),
                        new QueuedToolExecutor(taskContext, callDecisionLog, turn, session),
                        () -> instructionRenderer.render(agentContext), sessionToolResolver.forSession(turn.agent(), session),
                        turn.agent().modelSettings(), turn.agent()::toolNameOf),
                turn.agent().maxRounds());
        // Before anything of the turn is started: a worker with a hook is left to stop by itself, and a
        // cancel that comes while the answers are applied finds the turn's task with one.
        taskContext.onCancel(() -> loop.cancel(turnId));
        applyAnswers(taskContext, callDecisionLog, turn, session, sessionEventTranslator);
        // What still waits was asked and told before: a request is told once, however often the turn parks.
        List<Interruption> askedBefore = callDecisionLog.interruptions(turnId, session.id());
        StoredSteeringInbox steering = new StoredSteeringInbox(sessionStore, turn);
        TurnContext context = new TurnContext(turnId, turn.sessionId(),
                new StoredTurnJournal(sessionStore, turn.sessionId(), taskContext::cancelRequested),
                sessionEventTranslator::report, steering, List.of(new AnswerHookAdvisor(hookRunner, agentContext)));

        // Whether the turn has begun is what the session says, not how often
        // its task was woken: a turn that waited in line was woken and has
        // still not said a word.
        TurnOutcome outcome;
        try {
            if (sessionStore.messages(turn.sessionId(), turnId).isEmpty()) {
                turnTaskMapper.began(turn);
                sessionEventTranslator.began();
                outcome = loop.run(context, TurnTaskMapper.userMessage(taskContext.task()));
            } else {
                outcome = loop.resume(context);
            }
            // A steering message that came after the loop's last look is not left behind with
            // the turn's end: the turn goes on with it. A turn that ends any other way hands
            // what still waits on once its task has ended (SteeringHandOver).
            while (outcome.status() == TurnOutcome.Status.COMPLETED && !steering.closeUnlessWaiting()) {
                outcome = loop.resume(context);
            }
        } catch (RuntimeException e) {
            // A turn that dies under the loop ends too; that it broke off is
            // told once the task has failed.
            if (taskContext.cancelRequested()) {
                ended(agentContext, turn, TurnStatus.CANCELLED, Optional.empty(), Optional.empty());
                throw e;
            }
            // A failure something under the turn could name (a rejected key, a rate limit) is
            // expected and the queue's one line says it; anything else is a fault, logged here
            // with its stack, since no one further up sees more than its message.
            if (Stream.iterate((Throwable) e, Objects::nonNull, Throwable::getCause)
                    .noneMatch(TurnFailedException.class::isInstance)) {
                log.error("Turn {} of session {} failed", turnId.value(), turn.sessionId().value(), e);
            }
            // The queue records the message as the turn's error; the kind is kept beside it.
            TurnFailure failure = new TurnFailure(TurnFailedException.failureOf(e).kind(), e.getMessage());
            taskContext.updateState(TurnTaskMapper.failedState(taskContext.task().state(), failure.kind()));
            ended(agentContext, turn, TurnStatus.FAILED, Optional.empty(), Optional.of(failure));
            throw e;
        }

        if (outcome.waits()) {
            List<Interruption> asked = callDecisionLog.interruptions(turnId, session.id()).stream()
                    .filter(open -> askedBefore.stream().noneMatch(before -> before.id().equals(open.id())))
                    .toList();
            if (!asked.isEmpty()) {
                sessionEventTranslator.interrupted(asked);
            }
            return park(taskContext, callDecisionLog, outcome);
        }
        taskContext.updateState(TurnTaskMapper.finishedState(statusOf(outcome), outcome));
        // The turn's own done is told once the queue has completed the task.
        sessionEventTranslator.ended(outcome);
        ended(agentContext, turn, statusOf(outcome), Optional.of(outcome), Optional.empty());
        return TaskOutcome.done(outcome.text());
    }

    /** The turn whose call started this one in the background; empty for any other turn. */
    private static Optional<TurnId> startedBy(TaskContext taskContext) {
        return taskContext.task().payload().get(TurnTaskMapper.STARTED_BY) instanceof String turnId
                ? Optional.of(TurnId.of(turnId)) : Optional.empty();
    }

    /** Lets the plugins know the turn is over. The turn has ended by then; nothing here can change that. */
    private void ended(AgentContext context, Turn turn, TurnStatus status, Optional<TurnOutcome> outcome,
                       Optional<TurnFailure> failure) {
        Turn ended = new Turn(turn.id(), turn.parentId(), turn.sessionId(), turn.agent(), status,
                List.of(), outcome, failure);
        hookRunner.run(SessionHook.TURN_END, context, asked -> ended);
    }

    /**
     * The turn waits, and its task parks. What it has to ask needs no
     * telling: whoever looks at the turn, or at a turn above it, reads the
     * open interruptions from the parked tasks.
     */
    private static TaskOutcome park(TaskContext taskContext, CallDecisionLog callDecisionLog, TurnOutcome outcome) {
        taskContext.updateState(Map.of(TurnTaskMapper.DECISIONS, callDecisionLog.toState()));
        // A turn that waits for nothing but answers from outside is parked
        // until it is told. Every other turn is parked on its children — and
        // the queue decides whether there is one left to wait for: a tool
        // that finished between the loop's last look and this line means
        // the task is requeued at once, where "wait for a message" would
        // let it sleep through a result that is already there.
        boolean onlyAnswers = outcome.waitingFor().stream().allMatch(callDecisionLog::isInterrupted);
        return onlyAnswers ? TaskOutcome.suspendUntilNotified() : TaskOutcome.suspendUntilChildren();
    }

    /**
     * What the caller answered since the turn was parked. An answer to a
     * tool approval runs the call again and hands it the answer — what the
     * answer means is for the hook that asked. An answer to anything else —
     * a question, a hand-off — is the call's result. That an approval has its answer is told
     * here, once: an answer that finds nothing waiting under its id is passed over. The call of a
     * turn told to stop meanwhile is not run: a cancel has walked the turn's tasks by then and would
     * never reach a task started after it.
     */
    @SuppressWarnings("unchecked")
    private void applyAnswers(TaskContext taskContext, CallDecisionLog callDecisionLog, Turn turn, Session session,
                              SessionEventTranslator sessionEventTranslator) {
        for (TaskNotification notification : taskContext.notifications()) {
            if (!INTERRUPTION_ANSWER.equals(notification.payload().get(KIND))) {
                continue;
            }
            String interruptionId = (String) notification.payload().get("interruptionId");
            InterruptionAnswer answer = new InterruptionAnswer(interruptionId,
                    (Map<String, Object>) notification.payload().get("answer"));
            Interruption interruption = callDecisionLog.answered(interruptionId, turn.id(), session.id()).orElse(null);
            if (interruption == null) {
                continue;       // answered twice, or never asked: nothing waits under this id
            }
            if (Interruption.TOOL_APPROVAL.equals(interruption.kind())) {
                sessionEventTranslator.resolved(interruption, Boolean.TRUE.equals(notification.payload().get(TIMED_OUT))
                        ? Resolution.TIMED_OUT
                        : answer.approved() ? Resolution.APPROVED
                        : Resolution.REJECTED);
                if (!taskContext.cancelRequested()) {
                    QueuedToolExecutor.startTool(taskContext, interruption.turnId(), interruption.sessionId(),
                            interruption.call(),
                            Optional.of(answer));
                }
            } else {
                callDecisionLog.resultFromAnswer(interruptionId, answer.text().orElse(""));
            }
        }
    }

    private static TurnStatus statusOf(TurnOutcome outcome) {
        return switch (outcome.status()) {
            case COMPLETED -> TurnStatus.COMPLETED;
            case INCOMPLETE -> TurnStatus.INCOMPLETE;
            case CANCELLED -> TurnStatus.CANCELLED;
            case WAITING -> TurnStatus.WAITING;
            case INTERRUPTED -> TurnStatus.INTERRUPTED;
        };
    }
}

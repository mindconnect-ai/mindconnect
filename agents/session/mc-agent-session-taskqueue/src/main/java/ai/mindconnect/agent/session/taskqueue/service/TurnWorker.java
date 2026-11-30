package ai.mindconnect.agent.session.taskqueue.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.session.api.domain.AgentContext;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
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
 * when a message arrives. A turn that is interrupted parks the same way and
 * is woken by the caller's answers.
 *
 * <p>The task is the turn's only record ({@link TurnTaskMapper}). What the
 * turn has said is in the session; what it has decided about its calls is
 * in the task's state ({@link CallDecisionLog}); everything else is looked up
 * again on every wake, so a turn can go on wherever a worker picks it up.
 */
final class TurnWorker implements TaskWorker {

    private static final String KIND = "kind";
    /** A notification from the caller: an answer to an interruption. */
    private static final String INTERRUPTION_ANSWER = "interruption-answer";
    /** In an answer: it is the approval time limit's rejection, not somebody's. */
    private static final String TIMED_OUT = "timedOut";

    private final SessionStore sessions;
    private final SessionToolResolver tools;
    private final ModelGateway gateway;
    private final HookRunner hooks;
    private final SessionEventHub events;
    private final TurnTaskMapper turns;
    private final InstructionRenderer instructions;

    TurnWorker(SessionStore sessions, SessionToolResolver tools, ModelGateway gateway, HookRunner hooks,
               SessionEventHub events, TurnTaskMapper turns, InstructionRenderer instructions) {
        this.sessions = sessions;
        this.tools = tools;
        this.gateway = gateway;
        this.hooks = hooks;
        this.events = events;
        this.turns = turns;
        this.instructions = instructions;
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
        var ahead = turns.stillAhead(taskContext.task());
        if (ahead.isPresent()) {
            return TaskOutcome.suspendUntil(ahead.get().value());
        }
        Turn turn = turns.turn(taskContext.task());
        TurnId turnId = turn.id();
        Session session = sessions.find(turn.sessionId()).orElseThrow();
        CallDecisionLog decisions = CallDecisionLog.fromState(taskContext.task().state().get(TurnTaskMapper.DECISIONS));
        SessionEventTranslator sessionEvents =
                new SessionEventTranslator(events, session, turn, turns.withTurnsAbove(taskContext.task()));

        applyAnswers(taskContext, decisions, turn, session, sessionEvents);
        // What still waits was asked and told before: a request is told once, however often the turn parks.
        List<Interruption> askedBefore = decisions.interruptions(turnId, session.id());

        AgentContext agentContext = new AgentContext(session, turn.agent(), turnId);
        AgentLoop loop = new DefaultAgentLoop(
                new DefaultAgentRound(
                        new HookedModelGateway(gateway, hooks, agentContext),
                        new QueuedToolExecutor(taskContext, decisions, turn, session),
                        () -> instructions.render(agentContext), tools.forSession(turn.agent(), session),
                        turn.agent().modelSettings()),
                turn.agent().maxRounds());
        taskContext.onCancel(() -> loop.cancel(turnId.value()));
        StoredSteeringInbox steering = new StoredSteeringInbox(sessions, turn);
        TurnContext context = new TurnContext(turnId.value(), turn.sessionId().value(),
                new StoredTurnJournal(sessions, turn.sessionId(), taskContext::cancelRequested),
                sessionEvents::report, steering, List.of(new AnswerHookAdvisor(hooks, agentContext)));

        // Whether the turn has begun is what the session says, not how often
        // its task was woken: a turn that waited in line was woken and has
        // still not said a word.
        TurnOutcome outcome;
        try {
            if (sessions.messages(turn.sessionId(), turnId).isEmpty()) {
                sessionEvents.began();
                outcome = loop.start(context, TurnTaskMapper.userMessage(taskContext.task()));
            } else {
                outcome = loop.resume(context);
            }
            // A steering message that came after the loop's last look is not left behind with
            // the turn's end: the turn goes on with it.
            while (outcome.status() == TurnOutcome.Status.COMPLETED && !steering.closeUnlessWaiting()) {
                outcome = loop.resume(context);
            }
            if (!outcome.waits() && outcome.status() != TurnOutcome.Status.COMPLETED) {
                steering.discard();
            }
        } catch (RuntimeException e) {
            // A turn that dies under the loop ends too; that it broke off is
            // told once the task has failed (TurnStopReporter).
            try {
                steering.discard();
            } catch (RuntimeException notDiscarded) {
                e.addSuppressed(notDiscarded);      // why the turn broke off matters more
            }
            if (taskContext.cancelRequested()) {
                ended(agentContext, turn, TurnStatus.CANCELLED, Optional.empty(), Optional.empty());
                throw e;
            }
            // The queue records the message as the turn's error; the kind is kept beside it.
            TurnFailure failure = new TurnFailure(TurnFailedException.failureOf(e).kind(), e.getMessage());
            taskContext.updateState(TurnTaskMapper.failedState(taskContext.task().state(), failure.kind()));
            ended(agentContext, turn, TurnStatus.FAILED, Optional.empty(), Optional.of(failure));
            throw e;
        }

        if (outcome.waits()) {
            List<Interruption> asked = decisions.interruptions(turnId, session.id()).stream()
                    .filter(open -> askedBefore.stream().noneMatch(before -> before.id().equals(open.id())))
                    .toList();
            if (!asked.isEmpty()) {
                sessionEvents.interrupted(asked);
            }
            return park(taskContext, decisions, outcome);
        }
        taskContext.updateState(TurnTaskMapper.finishedState(statusOf(outcome), outcome));
        // The turn's own done is told once the queue has completed the task (TurnStopReporter).
        sessionEvents.ended(outcome);
        ended(agentContext, turn, statusOf(outcome), Optional.of(outcome), Optional.empty());
        return TaskOutcome.done(outcome.text());
    }

    /** Lets the plugins know the turn is over. The turn has ended by then; nothing here can change that. */
    private void ended(AgentContext context, Turn turn, TurnStatus status, Optional<TurnOutcome> outcome,
                       Optional<TurnFailure> failure) {
        Turn ended = new Turn(turn.id(), turn.parent(), turn.sessionId(), turn.agent(), status,
                List.of(), outcome, failure);
        hooks.run(SessionHook.TURN_END, context, asked -> ended);
    }

    /**
     * The turn waits, and its task parks. What it has to ask needs no
     * telling: whoever looks at the turn, or at a turn above it, reads the
     * open interruptions from the parked tasks.
     */
    private static TaskOutcome park(TaskContext taskContext, CallDecisionLog decisions, TurnOutcome outcome) {
        taskContext.updateState(Map.of(TurnTaskMapper.DECISIONS, decisions.toState()));
        // A turn that waits for nothing but answers from outside is parked
        // until it is told. Every other turn is parked on its children — and
        // the queue decides whether there is one left to wait for: a tool
        // that finished between the loop's last look and this line means
        // the task is requeued at once, where "wait for a message" would
        // let it sleep through a result that is already there.
        boolean onlyAnswers = outcome.waitingFor().stream().allMatch(decisions::isInterrupted);
        return onlyAnswers ? TaskOutcome.suspendUntilNotified() : TaskOutcome.suspendUntilChildren();
    }

    /**
     * What the caller answered since the turn was parked. An answer to a
     * tool approval runs the call again and hands it the answer — what the
     * answer means is for the hook that asked. An answer to anything else —
     * a question, a hand-off — is the call's result. That an approval has its answer is told
     * here, once: an answer that finds nothing waiting under its id is passed over.
     */
    @SuppressWarnings("unchecked")
    private void applyAnswers(TaskContext taskContext, CallDecisionLog decisions, Turn turn, Session session,
                              SessionEventTranslator sessionEvents) {
        for (TaskNotification notification : taskContext.notifications()) {
            if (!INTERRUPTION_ANSWER.equals(notification.payload().get(KIND))) {
                continue;
            }
            String interruptionId = (String) notification.payload().get("interruptionId");
            InterruptionAnswer answer = new InterruptionAnswer(interruptionId,
                    (Map<String, Object>) notification.payload().get("answer"));
            Interruption interruption = decisions.answered(interruptionId, turn.id(), session.id()).orElse(null);
            if (interruption == null) {
                continue;       // answered twice, or never asked: nothing waits under this id
            }
            if (Interruption.TOOL_APPROVAL.equals(interruption.kind())) {
                sessionEvents.resolved(interruption, Boolean.TRUE.equals(notification.payload().get(TIMED_OUT))
                        ? Resolution.TIMED_OUT
                        : answer.approved() ? Resolution.APPROVED
                        : Resolution.REJECTED);
                QueuedToolExecutor.startTool(taskContext, TurnId.of(interruption.turnId()), SessionId.of(interruption.sessionId()),
                        interruption.call(),
                        Optional.of(answer));
            } else {
                decisions.resultFromAnswer(interruptionId, answer.text().orElse(""));
            }
        }
    }

    private static TurnStatus statusOf(TurnOutcome outcome) {
        return switch (outcome.status()) {
            case COMPLETED -> TurnStatus.COMPLETED;
            case INCOMPLETE -> TurnStatus.INCOMPLETE;
            case CANCELLED -> TurnStatus.CANCELLED;
            case WAITING -> TurnStatus.WAITING;
        };
    }
}

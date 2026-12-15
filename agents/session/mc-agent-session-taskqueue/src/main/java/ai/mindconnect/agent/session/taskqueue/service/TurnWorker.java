package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.session.domain.Session;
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
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.agent.session.service.StoredTurnJournal;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs a turn as a task. One execution turns the agent loop as far as it
 * goes; when the loop stops to wait for its tool calls, the task parks on
 * their tasks — holding no thread — and the queue wakes it when they have
 * ended. A call that asks somebody has not ended: what it asks and what it is
 * answered pass between the call's task and the session, and the turn waits
 * for it as for any call that takes its time.
 *
 * <p>The task is the turn's only record ({@link TurnTaskMapper}), and it
 * remembers nothing of the turn's progress: what the turn has said, and what
 * its calls asked and came back with, is in the session, read again on every
 * wake — a wake says only that there may be something to read — so a turn can
 * go on wherever a worker picks it up.
 *
 * <p>A turn that fails leaves no call behind: the calls that have not ended are stopped and closed
 * as those of a turn that is stopped ({@link TurnTaskMapper#stopCalls}), so none of them asks into
 * a turn that is over or writes its result after the session's next turn began.
 */
final class TurnWorker implements TaskWorker {

    private static final Logger log = LoggerFactory.getLogger(TurnWorker.class);

    private final SessionStore sessionStore;
    private final SessionToolResolver sessionToolResolver;
    private final Function<AgentContext, ModelGateway> turnModel;
    private final HookRunner hookRunner;
    private final TurnStream turnStream;
    private final TurnTaskMapper turnTaskMapper;
    private final InstructionRenderer instructionRenderer;

    /** @param turnModel the model a turn asks, with the session's hooks around it ({@link HookedModelGateway}) */
    TurnWorker(SessionStore sessionStore, SessionToolResolver sessionToolResolver,
               Function<AgentContext, ModelGateway> turnModel, HookRunner hookRunner,
               TurnStream turnStream, TurnTaskMapper turnTaskMapper, InstructionRenderer instructionRenderer) {
        this.sessionStore = sessionStore;
        this.sessionToolResolver = sessionToolResolver;
        this.turnModel = turnModel;
        this.hookRunner = hookRunner;
        this.turnStream = turnStream;
        this.turnTaskMapper = turnTaskMapper;
        this.instructionRenderer = instructionRenderer;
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
        Session session = sessionStore.findById(turn.sessionId()).orElseThrow();
        SessionEventTranslator sessionEventTranslator = turnStream.of(session, turn);

        AgentContext agentContext = new AgentContext(session, turn.agent(), turnId);
        AgentLoop loop = new DefaultAgentLoop(
                new DefaultAgentRound(
                        turnModel.apply(agentContext),
                        new QueuedToolExecutor(taskContext, sessionStore, turn),
                        () -> instructionRenderer.render(agentContext), sessionToolResolver.forSession(turn.agent(), session),
                        turn.agent().modelSettings(), turn.agent()::toolNameOf),
                turn.agent().maxRounds());
        // Before anything of the turn is started: a worker with a hook is left to stop by itself.
        taskContext.onCancel(() -> loop.cancel(turnId));
        StoredSteeringInbox steering = new StoredSteeringInbox(sessionStore, turn);
        TurnContext context = new TurnContext(turnId, turn.sessionId(),
                new StoredTurnJournal(sessionStore, turn.sessionId(), taskContext::cancelRequested),
                sessionEventTranslator::report, steering, List.of(new AnswerHookAdvisor(hookRunner, agentContext)));

        // Whether the turn has begun is what the session says, not how often
        // its task was woken: a turn that waited in line was woken and has
        // still not said a word.
        TurnOutcome outcome;
        try {
            if (sessionStore.findMessages(turn.sessionId(), turnId).isEmpty()) {
                taskContext.updateState(Map.of(TurnTaskMapper.BEGUN, true));
                turnTaskMapper.began(turn);
                sessionEventTranslator.began();
                outcome = loop.run(context, TurnTaskMapper.userMessage(taskContext.task()));
            } else {
                outcome = loop.resume(context, List.of());
            }
            // A steering message that came after the loop's last look is not left behind with
            // the turn's end: the turn goes on with it. A turn that ends any other way hands
            // what still waits on once its task has ended (SteeringHandOver).
            while (outcome.status() == TurnOutcome.Status.COMPLETED && !steering.closeUnlessWaiting()) {
                outcome = loop.resume(context, List.of());
            }
        } catch (RuntimeException e) {
            // A turn that dies under the loop ends too; that it broke off is
            // told once the task has failed.
            if (taskContext.cancelRequested()) {
                ended(sessionEventTranslator, agentContext, turn, TurnStatus.CANCELLED, Optional.empty(), Optional.empty());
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
            taskContext.updateState(TurnTaskMapper.failedState(failure.kind()));
            // Before the task fails: the session's next turn waits for the task that closes this one's calls.
            turnTaskMapper.stopCalls(turnId);
            ended(sessionEventTranslator, agentContext, turn, TurnStatus.FAILED, Optional.empty(), Optional.of(failure));
            throw e;
        }

        if (outcome.waits()) {
            // On its calls, and the queue decides whether one is left to wait for: with all of them
            // ended between the loop's last look and this line the task is requeued at once, and
            // reads the results they wrote.
            return TaskOutcome.suspendUntilChildren();
        }
        taskContext.updateState(TurnTaskMapper.finishedState(statusOf(outcome), outcome));
        // The turn's own done is told once the queue has completed the task.
        ended(sessionEventTranslator, agentContext, turn, statusOf(outcome), Optional.of(outcome), Optional.empty());
        return TaskOutcome.done(outcome.text());
    }

    /**
     * Tells the caller of a sub-agent's turn that it is over, then lets the plugins know. The turn has ended by
     * then; nothing here can change that.
     */
    private void ended(SessionEventTranslator told, AgentContext context, Turn turn, TurnStatus status,
                       Optional<TurnOutcome> outcome, Optional<TurnFailure> failure) {
        Turn ended = new Turn(turn.id(), turn.parentId(), turn.sessionId(), turn.agent(), status,
                List.of(), outcome, failure);
        told.ended(ended);
        hookRunner.run(SessionHook.TURN_END, context, asked -> ended);
    }

    /** How a turn ended whose loop came back with an outcome that does not wait. */
    private static TurnStatus statusOf(TurnOutcome outcome) {
        return switch (outcome.status()) {
            case COMPLETED -> TurnStatus.COMPLETED;
            case INCOMPLETE -> TurnStatus.INCOMPLETE;
            case CANCELLED -> TurnStatus.CANCELLED;
            case WAITING, INTERRUPTED -> throw new IllegalStateException("A turn that waits has not ended");
        };
    }
}

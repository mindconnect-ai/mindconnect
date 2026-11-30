package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.api.domain.SessionStatus;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * {@link TurnService} on the task queue: a turn is a task, each of its tool
 * calls a child task, each sub-agent a child turn task. This class only
 * puts work on the queue and reads what the queue and the session store
 * say — it runs nothing itself and keeps no turn anywhere, so any instance
 * can answer for a turn another one's workers run.
 *
 * <p>The turns of one session run one after the other, in the order they
 * were submitted ({@link SessionTurnOrder}) — a message a sub-session sends
 * to its parent is such a turn and waits its turn like any other.
 *
 * <p>A turn that has to ask comes back: its task parks, the turn reads as
 * {@link TurnStatus#INTERRUPTED} with its interruptions, and nothing
 * happens until {@link #resume} hands the answers to the tasks that wait.
 *
 * <p>What only this object knows is what the turns it ran said — events are
 * heard in the process whose workers published them.
 */
public final class DefaultTurnService implements TurnService {

    private final TurnAcceptor acceptor;
    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final SessionTurnOrder order;
    private final SessionEventHub eventHub;
    private final SessionInbox inbox;
    private final InterruptionAnswerDispatcher answerDispatcher;
    private final Function<SessionId, List<SessionId>> childSessions;
    private final StopWaiters stopWaiters;

    /**
     * @param sharedState where the order of a session's turns is kept — the
     *                    queue's shared state, so the order holds for every
     *                    process that works on the queue
     * @param eventHub      where the turns report; the same hubs the workers
     *                    publish to, which is where subscribers are heard
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    DefaultTurnService(TurnAcceptor acceptor, SessionStore sessionStore, TaskQueue queue,
                       SharedStateStore sharedState, SessionEventHub eventHub, ScopeSupplier scopeSupplier,
                       Function<SessionId, List<SessionId>> childSessions) {
        this.acceptor = acceptor;
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = new TurnTaskMapper(queue, scopeSupplier);
        this.order = new SessionTurnOrder(sharedState, scopeSupplier);
        this.eventHub = eventHub;
        this.inbox = new SessionInbox(sessionStore, queue, turnTaskMapper, order);
        this.answerDispatcher = new InterruptionAnswerDispatcher(sessionStore, queue, turnTaskMapper, eventHub);
        this.childSessions = childSessions;
        this.stopWaiters = new StopWaiters(this, queue, order::last, childSessions, scopeSupplier);
    }

    @Override
    public TurnId submit(TurnRequest request) {
        TurnAcceptor.Accepted accepted = acceptor.accept(request);
        Turn turn = accepted.turn();
        turnTaskMapper.submit(accepted, order.enqueue(turn.sessionId(), turn.id()));
        return turn.id();
    }

    /**
     * Lines up a turn a tool call handed to a sub-agent session, which the
     * call submits as its child: in the session's line it is the turn
     * {@link #runningTurn} finds while it runs, so a message sent to that
     * session meanwhile is steered into it instead of starting a second turn.
     *
     * @return the turn of the session it has to wait for, empty when none
     */
    Optional<TurnId> lineUp(Turn turn) {
        return order.enqueue(turn.sessionId(), turn.id());
    }

    @Override
    public boolean steer(TurnId turnId, String message) {
        return inbox.steer(turnTaskMapper.turn(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId)), message);
    }

    @Override
    public List<WaitingMessage> waitingMessages(SessionId sessionId) {
        return inbox.waitingMessages(sessionId);
    }

    @Override
    public boolean withdraw(SessionId sessionId, String messageId) {
        return inbox.withdraw(sessionId, messageId);
    }

    @Override
    public int withdrawAll(SessionId sessionId) {
        return inbox.withdrawAll(sessionId);
    }

    @Override
    public Optional<Turn> find(TurnId turnId) {
        return turnTaskMapper.turn(turnId);
    }

    @Override
    public Optional<Turn> runningTurn(SessionId sessionId) {
        // From the end of the session's line back to the first turn that has not ended.
        Optional<Turn> running = Optional.empty();
        Optional<TurnId> next = order.last(sessionId);
        while (next.isPresent()) {
            Optional<Turn> turn = turnTaskMapper.turn(next.get());
            // A turn cancelled while it stood in line ended without being run: the turns before it may still run.
            if (turn.isEmpty() || turn.get().status().isFinal() && !turnTaskMapper.cancelledInLine(next.get())) {
                break;
            }
            if (!turn.get().status().isFinal()) {
                running = turn;
            }
            next = turnTaskMapper.before(next.get());
        }
        return running;
    }

    @Override
    public List<TurnMessage> messages(TurnId turnId) {
        return turnTaskMapper.turn(turnId)
                .map(turn -> sessionStore.messages(turn.sessionId(), turnId))
                .orElse(List.of());
    }

    @Override
    public void resume(TurnId turnId, List<InterruptionAnswer> answers) {
        answerDispatcher.dispatch(turnTaskMapper.turn(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId)), answers);
    }

    @Override
    public List<Interruption> openInterruptions(SessionId sessionId) {
        List<Interruption> open = new ArrayList<>();
        runningTurn(sessionId).ifPresent(turn -> open.addAll(turn.interruptions()));
        for (SessionId child : childSessions.apply(sessionId)) {
            open.addAll(openInterruptions(child));
        }
        // A sub-agent's interruption is also its caller's turn's while the caller waits for it: once is enough.
        return open.stream().distinct().toList();
    }

    @Override
    public CompletableFuture<Turn> whenStopped(TurnId turnId) {
        if (find(turnId).isEmpty()) {
            throw new IllegalArgumentException("There is no turn " + turnId);
        }
        return stopWaiters.whenStopped(turnId);
    }

    @Override
    public SessionStatus sessionStatus(SessionId sessionId) {
        return stopWaiters.sessionStatus(sessionId);
    }

    @Override
    public CompletableFuture<SessionStatus> whenIdle(SessionId sessionId) {
        return stopWaiters.whenIdle(sessionId);
    }

    @Override
    public Subscription subscribe(TurnId turnId, SessionEventListener listener) {
        // A turn nobody knows from here says nothing, and nothing is there to wait for.
        return turnTaskMapper.turn(turnId)
                .map(turn -> eventHub.follow(turnId, turn.sessionId(), () -> turnTaskMapper.turn(turnId), listener))
                .orElse(() -> { });
    }

    @Override
    public void cancel(TurnId turnId) {
        List<Turn> parked = turnTaskMapper.parkedTurns(turnId);
        queue.cancel(turnId.value());       // walks the task tree: tool calls and sub-agents with it
        // That a turn was cancelled is told once the queue has recorded it, whether it ran or
        // was parked (TurnStopReporter). A parked one has no worker left to close its calls.
        for (Turn turn : parked) {
            closeOpenCalls(turn);
            inbox.discardSteering(turn);
        }
    }

    /**
     * Answers the calls a cancelled turn was waiting for. A call without a
     * result is a history no provider accepts: the session's next turn would
     * fail on it.
     */
    private void closeOpenCalls(Turn turn) {
        List<TurnMessage> results = TurnHistory.failedResultsForOpenToolCalls(
                        TurnHistory.currentTurn(sessionStore.messages(turn.sessionId())),
                        "Cancelled by user before the tool finished").stream()
                .map(result -> result.inTurn(turn.id().value()))
                .toList();
        if (!results.isEmpty()) {
            sessionStore.append(turn.sessionId(), results);
        }
    }
}

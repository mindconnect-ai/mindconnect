package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * {@link TurnService} on the task queue: a turn is a task, each of its tool
 * calls a child task, each sub-agent a child turn task. This class only
 * puts work on the queue and reads what the queue and the session store
 * say — it runs nothing itself and keeps no turn anywhere, so any instance
 * can answer for a turn another one's workers run.
 *
 * <p>The turns of one session run one after the other, in the order they
 * were submitted.
 *
 * <p>A turn whose calls have all ended or ask reads as {@link TurnStatus#INTERRUPTED} until
 * {@link #submitResume(TurnId, List)} hands an answer to a call that waits.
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
     * @param queueing    the mapper, the line of a session's turns and the answer dispatcher the
     *                    plugin shares with the workers and the cleanup
     * @param eventHub      where the turns report; the same hubs the workers
     *                    publish to, which is where subscribers are heard
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    DefaultTurnService(TurnAcceptor acceptor, SessionStore sessionStore, TaskQueue queue,
                       TurnQueueing queueing, SessionEventHub eventHub,
                       Function<SessionId, List<SessionId>> childSessions) {
        this.acceptor = acceptor;
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.order = queueing.order();
        this.turnTaskMapper = queueing.turnTaskMapper();
        this.eventHub = eventHub;
        this.inbox = new SessionInbox(sessionStore, queue, turnTaskMapper);
        this.answerDispatcher = queueing.answerDispatcher();
        this.childSessions = childSessions;
        this.stopWaiters = new StopWaiters(this, queue, turnTaskMapper, sessionStore,
                // A turn behind the one that began last never ran: it was withdrawn while it stood in line.
                session -> order.lastBegun(session).or(() -> order.last(session)), childSessions, queueing.scope());
    }

    @Override
    public TurnId submit(TurnRequest request, TurnListener listener) {
        return submit(request, Optional.empty(), listener);
    }

    /**
     * As {@link #submit(TurnRequest, TurnListener)}, for a sub-agent's turn a tool call starts in the
     * background: the turn is no child of the call, yet its start and end are told as a sub-agent's.
     *
     * @param startedBy the turn whose call starts this one
     */
    TurnId submitInBackground(TurnRequest request, TurnId startedBy) {
        return submit(request, Optional.of(startedBy), TurnListener.NOBODY);
    }

    private TurnId submit(TurnRequest request, Optional<TurnId> startedBy, TurnListener listener) {
        TurnAcceptor.Accepted accepted = acceptor.accept(request);
        Turn turn = accepted.turn();
        Subscription place = listen(turn, listener);
        try {
            turnTaskMapper.submit(accepted, order.enqueue(turn.sessionId(), turn.id()), startedBy);
        } catch (RuntimeException e) {
            place.close();
            throw e;
        }
        return turn.id();
    }

    @Override
    public Subscription listen(TurnId turnId, TurnListener listener) {
        Turn turn = turnTaskMapper.turn(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId));
        return eventHub.follow(turn.sessionId(), turnId, listener);
    }

    /** Puts the listener in place on the turn, before it is set going; nobody takes no place. */
    private Subscription listen(Turn turn, TurnListener listener) {
        return listener == TurnListener.NOBODY ? () -> { } : eventHub.follow(turn.sessionId(), turn.id(), listener);
    }

    /**
     * Lines up a turn a tool call handed to a sub-agent session, which the
     * call submits as its child: in the session's line it is the turn
     * {@link #findUnfinishedTurn} finds while it runs, so a message sent to that
     * session meanwhile is steered into it instead of starting a second turn.
     *
     * @return the turn of the session it has to wait for, empty when none
     */
    Optional<TurnId> lineUp(Turn turn) {
        return order.enqueue(turn.sessionId(), turn.id());
    }

    @Override
    public Steering steer(TurnId turnId, List<ContentPart> content) {
        return inbox.steer(turnTaskMapper.turn(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId)), content);
    }

    @Override
    public List<WaitingMessage> getWaitingMessages(SessionId sessionId) {
        return inbox.waitingMessages(sessionId);
    }

    @Override
    public boolean withdrawMessage(SessionId sessionId, String messageId) {
        return inbox.withdraw(sessionId, messageId);
    }

    @Override
    public int withdrawAllMessages(SessionId sessionId) {
        return inbox.withdrawAll(sessionId);
    }

    @Override
    public Optional<Turn> findTurn(TurnId turnId) {
        return turnTaskMapper.turn(turnId);
    }

    @Override
    public Optional<Turn> findUnfinishedTurn(SessionId sessionId) {
        return turnTaskMapper.unfinishedTurns(sessionId).stream().findFirst();
    }

    @Override
    public List<TurnMessage> getMessages(SessionId sessionId, TurnId turnId) {
        return sessionStore.findMessages(sessionId, turnId);
    }

    @Override
    public AnswerDelivery submitResume(TurnId turnId, List<InterruptionAnswer> answers) {
        Turn turn = turnTaskMapper.turn(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId));
        // All of them looked up first: an answer to a call nobody made must not leave the ones before it delivered.
        for (InterruptionAnswer given : answers) {
            if (turnTaskMapper.calls(turnId.value(), given.interruptionId()).isEmpty()) {
                throw new IllegalArgumentException("Turn " + turnId + " has no open interruption " + given.interruptionId());
            }
        }
        return submitResume(List.of(turn), answers);
    }

    @Override
    public List<Interruption> getOpenInterruptions(SessionId sessionId) {
        return openInterruptions(unfinishedTurnsOfTree(sessionId));
    }

    /** What the turns ask, each question once: a sub-agent's is also its caller's turn's while the caller waits for it. */
    private static List<Interruption> openInterruptions(List<Turn> unfinished) {
        return unfinished.stream().flatMap(turn -> turn.interruptions().stream()).distinct().toList();
    }

    /** The turn that has not ended of the session and of each session beneath it, the session's own first. */
    private List<Turn> unfinishedTurnsOfTree(SessionId sessionId) {
        List<Turn> unfinished = new ArrayList<>();
        findUnfinishedTurn(sessionId).ifPresent(unfinished::add);
        for (SessionId child : childSessions.apply(sessionId)) {
            unfinished.addAll(unfinishedTurnsOfTree(child));
        }
        return unfinished;
    }

    @Override
    public AnswerDelivery submitResume(SessionId sessionId, List<InterruptionAnswer> answers) {
        // The session's own turn first: a sub-agent's call it waits for is found under it, one in the background under its own.
        return submitResume(unfinishedTurnsOfTree(sessionId), answers);
    }

    /**
     * Hands each answer to the call it names under the first of {@code turns} it waits under, and
     * says what arrived.
     *
     * @param turns the turns the answers may be for: one turn, or the turns of a session tree that
     *              have not ended, the session's own first
     */
    private AnswerDelivery submitResume(List<Turn> turns, List<InterruptionAnswer> answers) {
        Set<TurnId> resumed = new LinkedHashSet<>();
        List<NotDelivered> notDelivered = new ArrayList<>();
        List<InterruptionAnswer> delivered = new ArrayList<>();
        for (InterruptionAnswer answer : answers) {
            hand(answer, turns, resumed).ifPresentOrElse(reason -> notDelivered.add(new NotDelivered(answer, reason)),
                    () -> delivered.add(answer));
        }
        // What an approval for the session covers besides: the caller gave no such answer, so none of them is reported back.
        // Only an approval that arrived covers anything: one an earlier answer beat approves nothing beside it.
        for (InterruptionAnswer covered : InterruptionAnswerDispatcher.sessionApprovals(delivered, openInterruptions(turns))) {
            hand(covered, turns, resumed);
        }
        return new AnswerDelivery(List.copyOf(resumed), notDelivered);
    }

    /**
     * Hands the answer to the call it names under the first of the turns it waits under.
     *
     * @param turns   the turns the answer may be for, in the order they are looked through
     * @param resumed where the turn that took the answer is added
     * @return why the answer was not delivered; empty when it was. {@link Reason#NOT_WAITING} where
     *         none of the turns has a call of that id waiting
     */
    private Optional<Reason> hand(InterruptionAnswer answer, List<Turn> turns, Set<TurnId> resumed) {
        for (Turn turn : turns) {
            List<TaskRecord> waiting = answerDispatcher.waiting(turn.id(), answer);
            if (!waiting.isEmpty()) {
                Optional<Reason> refused = answerDispatcher.deliver(waiting, turn, answer, Optional.empty());
                if (refused.isEmpty()) {
                    resumed.add(turn.id());
                }
                return refused;
            }
        }
        return Optional.of(Reason.NOT_WAITING);
    }

    @Override
    public Turn awaitStandstill(TurnId turnId) {
        return stopWaiters.awaitStandstill(turnId, Optional.empty());
    }

    @Override
    public Turn awaitStandstill(TurnId turnId, Duration timeout) {
        return stopWaiters.awaitStandstill(turnId, Optional.of(timeout));
    }

    @Override
    public SessionStatus getSessionStatus(SessionId sessionId) {
        return stopWaiters.getSessionStatus(sessionId);
    }

    @Override
    public SessionStatus awaitIdle(SessionId sessionId) {
        return stopWaiters.awaitIdle(sessionId, Optional.empty());
    }

    @Override
    public SessionStatus awaitIdle(SessionId sessionId, Duration timeout) {
        return stopWaiters.awaitIdle(sessionId, Optional.of(timeout));
    }

    /** The waits, for whoever adds them to the queue as a listener once the turns' stops are told there. */
    StopWaiters stopWaiters() {
        return stopWaiters;
    }

    @Override
    public void cancel(TurnId turnId) {
        // A turn of another namespace does not exist from here: nothing to stop, as for an unknown id.
        if (turnTaskMapper.turn(turnId).isEmpty()) return;
        // Before the stop: once a turn has ended its session's next turn looks for the task that closes its calls.
        turnTaskMapper.submitClose(turnId);
        queue.cancel(turnId.value());       // walks the task tree: tool calls and sub-agents with it
    }
}

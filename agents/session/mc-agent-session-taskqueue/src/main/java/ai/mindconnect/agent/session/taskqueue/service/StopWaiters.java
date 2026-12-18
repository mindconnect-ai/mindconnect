package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * The waits for a stop: for a turn to stand still, and for a session tree to stop working or to
 * ask. Both are questions about how the queue's tasks stand, and neither can change unless a task
 * ends or parks, so each such transition looks at every wait again, reading the turn or the
 * session as it stands then.
 *
 * <p>The queue tells a transition only in the process that made it. Where several processes
 * work on one queue — a store in Postgres shared by several nodes — work may end on another
 * node, and nothing here says so: for that every wait also looks again every {@link #RECHECK},
 * which is the only polling, bounded and with nothing else to hook.
 */
final class StopWaiters implements TaskListener {

    /** How often a wait looks again without a transition heard here: for work that ends in another process. */
    static final Duration RECHECK = Duration.ofSeconds(2);

    private final TurnService turnService;
    private final TurnTaskMapper turnTaskMapper;
    private final StoppedTurnReader stoppedTurnReader;
    private final SessionStatusReader statusReader;
    private final ScopeSupplier scope;
    private final Set<Waiter<?>> waiters = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    /**
     * One wait: the scope it was asked in, what it waits for — empty while that has not come — and
     * whom to tell.
     *
     * @param sought given the turn whose end is the reason to look, as its task recorded it, or
     *               nothing for any other look
     */
    private record Waiter<T>(Scope scope, Function<Optional<Turn>, Optional<T>> sought, CompletableFuture<T> future) {

        void look(Optional<Turn> ended) {
            if (future.isDone()) {
                return;
            }
            try {
                sought.apply(ended).ifPresent(future::complete);
            } catch (RuntimeException e) {
                future.completeExceptionally(e);
            }
        }
    }

    /**
     * Hears nothing until it is added to {@code queue} as a listener, after whoever tells the turns'
     * stops: a wait then ends once the stop it waited for is told.
     *
     * @param lastTurn      the turn of a session that began to run last, ended or not
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    StopWaiters(TurnService turnService, TaskQueue queue, TurnTaskMapper turnTaskMapper, SessionStore sessionStore,
                Function<SessionId, Optional<TurnId>> lastTurn, Function<SessionId, List<SessionId>> childSessions,
                ScopeSupplier scope) {
        this.turnService = turnService;
        this.turnTaskMapper = turnTaskMapper;
        this.stoppedTurnReader = new StoppedTurnReader(sessionStore);
        this.statusReader = new SessionStatusReader(turnService, queue, lastTurn, childSessions);
        this.scope = scope;
    }

    SessionStatus getSessionStatus(SessionId sessionId) {
        return statusReader.status(sessionId);
    }

    /**
     * Waits until nothing in the session tree works any more.
     *
     * @param timeout how long at most; empty for as long as it takes
     * @return how the tree stands then; {@link SessionStatus#BUSY} when the time limit passed first
     */
    SessionStatus awaitIdle(SessionId sessionId, Optional<Duration> timeout) {
        return await(new Waiter<>(scope.get(),
                ended -> statusReader.findStandstill(sessionId),
                new CompletableFuture<>()), timeout, "session").orElse(SessionStatus.BUSY);
    }

    /** The turn a call needs: one that is not there, or not in this namespace, is not found. */
    Turn existingTurn(TurnId turnId) {
        return turnService.findTurn(turnId).orElseThrow(() -> new NotFoundException("There is no turn " + turnId.value()));
    }

    /**
     * Waits until the turn stands still. Its own end is taken from the record the queue hands over
     * with it: the queue may forget an ended task before anyone reads it again.
     *
     * @param timeout how long at most; empty for as long as it takes
     * @return the turn at its standstill, as a listener is told it, or as it stands when the time limit
     *         passed first
     * @throws NotFoundException if there is no such turn
     */
    Turn awaitStandstill(TurnId turnId, Optional<Duration> timeout) {
        existingTurn(turnId);
        Supplier<Turn> stands = () -> turnService.findTurn(turnId).orElseThrow(() -> new IllegalStateException(
                "Turn " + turnId.value() + " has ended and the queue has forgotten it"));
        return await(new Waiter<>(scope.get(),
                ended -> ended.filter(turn -> turn.id().equals(turnId))
                        .or(() -> Optional.of(stands.get()).filter(Turn::standsStill))
                        .map(stoppedTurnReader::asStopped),
                new CompletableFuture<>()), timeout, "turn").orElseGet(stands);
    }

    /**
     * Blocks until what the waiter waits for has come, looking now, at every transition of a task
     * and every {@link #RECHECK}.
     *
     * @return empty when the time limit passed first
     */
    private <T> Optional<T> await(Waiter<T> waiter, Optional<Duration> timeout, String waitedFor) {
        waiters.add(waiter);
        if (closed) {
            close();        // closed while the wait was being put in place: it fails like the others
        }
        recheckLater(waiter);
        try {
            waiter.look(Optional.empty());
            return Optional.of(timeout.isPresent()
                    ? waiter.future().get(timeout.get().toMillis(), TimeUnit.MILLISECONDS) : waiter.future().get());
        } catch (TimeoutException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the " + waitedFor, e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the " + waitedFor + " failed", e.getCause());
        } finally {
            waiters.remove(waiter);
            waiter.future().cancel(false);      // ends the rechecks; a completed one stays as it is
        }
    }

    /**
     * Fails every wait under way, and every wait asked for from here on: the runtime whose work
     * would end them is closed.
     */
    void close() {
        closed = true;
        waiters.forEach(waiter -> waiter.future().completeExceptionally(
                new IllegalStateException("The runtime was closed")));
    }

    /** For work that ends in another process: looks again every {@link #RECHECK} until the wait is over. */
    private void recheckLater(Waiter<?> waiter) {
        CompletableFuture.delayedExecutor(RECHECK.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (!waiter.future().isDone()) {
                scope.runIn(waiter.scope(), () -> waiter.look(Optional.empty()));
                recheckLater(waiter);
            }
        });
    }

    /** A task parked: a turn may wait for an answer now, which may bring its session to rest. */
    @Override
    public void onSuspended(TaskRecord task) {
        lookAgain(Optional.empty());
    }

    @Override
    public void onTerminal(TaskRecord task) {
        lookAgain(Optional.of(task).filter(ended -> TurnTaskMapper.TYPE.equals(ended.type())));
    }

    /**
     * Off the queue's thread, which a listener must not hold up: the waits read the store.
     *
     * @param endedTurn the task of a turn that has just ended
     */
    private void lookAgain(Optional<TaskRecord> endedTurn) {
        if (!waiters.isEmpty()) {
            Thread.ofVirtual().name("stop-waiters").start(() -> {
                Optional<Turn> ended = endedTurn.map(turnTaskMapper::turn);
                waiters.forEach(waiter -> scope.runIn(waiter.scope(), () -> waiter.look(ended)));
            });
        }
    }
}

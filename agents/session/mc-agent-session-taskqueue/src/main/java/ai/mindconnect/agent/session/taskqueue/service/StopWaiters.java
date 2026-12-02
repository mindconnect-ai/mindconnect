package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * The callers that wait for a turn to stand still or a session tree to stop working — and the
 * follows of turns, which wait on their stop events — woken by
 * the queue's transitions: a turn or a session can only come to rest when a task ends or parks,
 * so each such transition looks at every wait again, reading the turns as they stand then.
 * Nothing is kept but the waits: what they wait for is asked anew each time — except a turn's own
 * stop, which is read from the transition that made it: the queue may forget a finished turn under
 * its retention before anyone asks again, and a wait must not miss the end it was there for.
 *
 * <p>The queue tells a transition only in the process that made it. Where several processes
 * work on one queue — a store in Postgres shared by several nodes — a turn may end on another
 * node, and no transition here says so: for that each wait also looks again every
 * {@link #RECHECK}, which is the only polling, bounded and with nothing else to hook.
 */
final class StopWaiters implements TaskListener {

    /** How often a wait looks again without a transition heard here: for work that ends in another process. */
    static final Duration RECHECK = Duration.ofSeconds(2);

    private final TurnService turnService;
    private final TurnTaskMapper turnTaskMapper;
    private final SessionStatusReader statusReader;
    private final ScopeSupplier scope;
    private final Set<Waiter<?>> waiters = ConcurrentHashMap.newKeySet();

    /**
     * One wait: the scope it was asked in, how to tell that it is over — asked anew, or from a
     * transition as the queue tells it — and whom to tell.
     */
    private record Waiter<T>(Scope scope, Supplier<Optional<T>> stopped, Function<TaskRecord, Optional<T>> heard,
                             CompletableFuture<T> future) { }

    /**
     * Listens to {@code queue} from here on: the waits are woken by its transitions.
     *
     * @param lastTurn      the turn of a session that began to run last, ended or not
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    StopWaiters(TurnService turnService, TurnTaskMapper turnTaskMapper, TaskQueue queue,
                Function<SessionId, Optional<TurnId>> lastTurn, Function<SessionId, List<SessionId>> childSessions,
                ScopeSupplier scope) {
        this.turnService = turnService;
        this.turnTaskMapper = turnTaskMapper;
        this.statusReader = new SessionStatusReader(turnService, queue, lastTurn, childSessions);
        this.scope = scope;
        queue.addListener(this);
    }

    /**
     * Completes with the turn once it has ended or waits for an answer. The wait is in place before
     * the turn is looked up, so a stop after the lookup is heard, whatever the queue forgets later.
     *
     * @throws IllegalArgumentException if there is no such turn, or it stood still and was forgotten before this call
     */
    CompletableFuture<Turn> whenStopped(TurnId turnId) {
        String namespace = scope.namespace().value();
        Waiter<Turn> waiter = register(() -> turnService.find(turnId).filter(Turn::standsStill),
                task -> TurnTaskMapper.TYPE.equals(task.type()) && turnId.value().equals(task.id())
                        && namespace.equals(task.payload().get(CallerBoundWorker.NAMESPACE))
                        ? Optional.of(turnTaskMapper.turn(task)).filter(Turn::standsStill) : Optional.empty());
        // A turn forgotten by now may have stopped since the wait was in place: then the wait heard it.
        if (turnService.find(turnId).isEmpty() && !waiter.future().isDone()) {
            waiter.future().cancel(false);
            throw new IllegalArgumentException("There is no turn " + turnId);
        }
        return watch(waiter);
    }

    /** Follows the turn on {@code hub}, looking at it every {@link #RECHECK} for a stop made in another process. */
    TurnFollow follow(Turn turn, SessionEventListener listener, SessionEventHub hub) {
        return new FollowedTurn(turn, listener, turnService).begin(hub, this);
    }

    /**
     * Runs {@code look} every {@link #RECHECK}, in the scope current now, until the returned future is
     * done: for a turn that stops in another process. No transition here wakes it, since a stop made
     * here is told by its own event.
     */
    CompletableFuture<Void> everyRecheck(Runnable look) {
        Scope asked = scope.get();
        CompletableFuture<Void> looking = new CompletableFuture<>();
        recheckLater(asked, look, looking);
        return looking;
    }

    private void recheckLater(Scope asked, Runnable look, CompletableFuture<Void> looking) {
        CompletableFuture.delayedExecutor(RECHECK.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (looking.isDone()) {
                return;
            }
            try {
                scope.runIn(asked, look);
            } catch (RuntimeException e) {
                looking.completeExceptionally(e);
                return;
            }
            recheckLater(asked, look, looking);
        });
    }

    SessionStatus sessionStatus(SessionId sessionId) {
        return statusReader.status(sessionId);
    }

    /** Completes once the session tree is no longer busy, with how it stands then. */
    CompletableFuture<SessionStatus> whenIdle(SessionId sessionId) {
        return watch(register(() -> Optional.of(statusReader.status(sessionId))
                .filter(status -> status != SessionStatus.BUSY), task -> Optional.empty()));
    }

    /** A task parked: a turn may wait for an answer now, which ends a wait as well as an end does. */
    @Override
    public void onSuspended(TaskRecord task) {
        hear(task);
        lookAgain();
    }

    @Override
    public void onTerminal(TaskRecord task) {
        hear(task);
        lookAgain();
    }

    private <T> Waiter<T> register(Supplier<Optional<T>> stopped, Function<TaskRecord, Optional<T>> heard) {
        Waiter<T> waiter = new Waiter<>(scope.get(), stopped, heard, new CompletableFuture<>());
        waiters.add(waiter);
        // Completed or dropped by the caller alike: the wait is over.
        waiter.future().whenComplete((result, failure) -> waiters.remove(waiter));
        return waiter;
    }

    private <T> CompletableFuture<T> watch(Waiter<T> waiter) {
        look(waiter);
        lookLater(waiter);
        return waiter.future();
    }

    /** On the queue's thread, reading nothing but the transition's record. */
    private void hear(TaskRecord task) {
        for (Waiter<?> waiter : waiters) {
            hear(waiter, task);
        }
    }

    private <T> void hear(Waiter<T> waiter, TaskRecord task) {
        if (waiter.future().isDone()) {
            return;
        }
        try {
            waiter.heard().apply(task).ifPresent(waiter.future()::complete);
        } catch (RuntimeException e) {
            waiter.future().completeExceptionally(e);
        }
    }

    /** Off the queue's thread, which a listener must not hold up: the waits read the store. */
    private void lookAgain() {
        if (!waiters.isEmpty()) {
            Thread.ofVirtual().name("stop-waiters").start(() -> waiters.forEach(this::look));
        }
    }

    private void lookLater(Waiter<?> waiter) {
        CompletableFuture.delayedExecutor(RECHECK.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (!waiter.future().isDone()) {
                look(waiter);
                lookLater(waiter);
            }
        });
    }

    /** In the scope the wait was asked in: a turn of another namespace does not exist for it. */
    private <T> void look(Waiter<T> waiter) {
        if (waiter.future().isDone()) {
            return;
        }
        try {
            scope.callIn(waiter.scope(), waiter.stopped()::get).ifPresent(waiter.future()::complete);
        } catch (Exception e) {
            waiter.future().completeExceptionally(e);
        }
    }
}

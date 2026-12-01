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
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * The callers that wait for a turn to stand still or a session tree to stop working, woken by
 * the queue's transitions: a turn or a session can only come to rest when a task ends or parks,
 * so each such transition looks at every wait again, reading the turns as they stand then.
 * Nothing is kept but the waits: what they wait for is asked anew each time.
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
    private final SessionStatusReader statusReader;
    private final ScopeSupplier scope;
    private final Set<Waiter<?>> waiters = ConcurrentHashMap.newKeySet();

    /** One wait: the scope it was asked in, how to tell that it is over, and whom to tell. */
    private record Waiter<T>(Scope scope, Supplier<Optional<T>> stopped, CompletableFuture<T> future) { }

    /**
     * Listens to {@code queue} from here on: the waits are woken by its transitions.
     *
     * @param lastTurn      the turn at the end of a session's line, ended or not
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    StopWaiters(TurnService turnService, TaskQueue queue, Function<SessionId, Optional<TurnId>> lastTurn,
                Function<SessionId, List<SessionId>> childSessions, ScopeSupplier scope) {
        this.turnService = turnService;
        this.statusReader = new SessionStatusReader(turnService, queue, lastTurn, childSessions);
        this.scope = scope;
        queue.addListener(this);
    }

    /** Completes with the turn once it has ended or waits for an answer. */
    CompletableFuture<Turn> whenStopped(TurnId turnId) {
        return waitFor(() -> turnService.find(turnId).filter(turn -> turn.status().isFinal() || turn.waitsForAnswer()));
    }

    SessionStatus sessionStatus(SessionId sessionId) {
        return statusReader.status(sessionId);
    }

    /** Completes once the session tree is no longer busy, with how it stands then. */
    CompletableFuture<SessionStatus> whenIdle(SessionId sessionId) {
        return waitFor(() -> Optional.of(statusReader.status(sessionId)).filter(status -> status != SessionStatus.BUSY));
    }

    /** A task parked: a turn may wait for an answer now, which ends a wait as well as an end does. */
    @Override
    public void onSuspended(TaskRecord task) {
        lookAgain();
    }

    @Override
    public void onTerminal(TaskRecord task) {
        lookAgain();
    }

    private <T> CompletableFuture<T> waitFor(Supplier<Optional<T>> stopped) {
        Waiter<T> waiter = new Waiter<>(scope.get(), stopped, new CompletableFuture<>());
        waiters.add(waiter);
        // Completed or dropped by the caller alike: the wait is over.
        waiter.future().whenComplete((result, failure) -> waiters.remove(waiter));
        look(waiter);
        lookLater(waiter);
        return waiter.future();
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

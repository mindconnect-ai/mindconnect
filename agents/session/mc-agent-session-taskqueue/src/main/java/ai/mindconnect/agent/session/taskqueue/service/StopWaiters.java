package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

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
 * The waits for a session tree to stop working, and the follows of turns. A session can only come
 * to rest when a task ends or parks, so each such transition looks at every wait for rest again,
 * reading the session as it stands then; a follow waits on its turn's stop events instead.
 *
 * <p>The queue tells a transition only in the process that made it. Where several processes
 * work on one queue — a store in Postgres shared by several nodes — work may end on another
 * node, and nothing here says so: for that every wait and every follow also looks again every
 * {@link #RECHECK}, which is the only polling, bounded and with nothing else to hook.
 */
final class StopWaiters implements TaskListener {

    /** How often a wait looks again without a transition heard here: for work that ends in another process. */
    static final Duration RECHECK = Duration.ofSeconds(2);

    private final TurnService turnService;
    private final SessionStatusReader statusReader;
    private final ScopeSupplier scope;
    private final Set<Waiter> waiters = ConcurrentHashMap.newKeySet();

    /** One wait for rest: the scope it was asked in, the session tree, and whom to tell. */
    private record Waiter(Scope scope, SessionId sessionId, CompletableFuture<SessionStatus> future) { }

    /**
     * Listens to {@code queue} from here on: the waits are woken by its transitions.
     *
     * @param lastTurn      the turn of a session that began to run last, ended or not
     * @param childSessions the sessions opened under a session — a sub-agent's, a fork taken as a child
     */
    StopWaiters(TurnService turnService, TaskQueue queue, Function<SessionId, Optional<TurnId>> lastTurn,
                Function<SessionId, List<SessionId>> childSessions, ScopeSupplier scope) {
        this.turnService = turnService;
        this.statusReader = new SessionStatusReader(turnService, queue, lastTurn, childSessions);
        this.scope = scope;
        queue.addListener(this);
    }

    /** Follows the turn on {@code hub}, looking at it every {@link #RECHECK} for a stop made in another process. */
    TurnFollow follow(Turn turn, SessionEventListener listener, SessionEventHub hub) {
        return new FollowedTurn(turn, listener, turnService).begin(hub, this);
    }

    /**
     * Runs {@code look} every {@link #RECHECK}, in the scope current now, until the returned future is
     * done: for work that ends in another process.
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
        Waiter waiter = new Waiter(scope.get(), sessionId, new CompletableFuture<>());
        waiters.add(waiter);
        CompletableFuture<Void> looking = everyRecheck(() -> look(waiter));
        // Completed or dropped by the caller alike: the wait is over.
        waiter.future().whenComplete((result, failure) -> {
            waiters.remove(waiter);
            looking.cancel(false);
        });
        look(waiter);
        return waiter.future();
    }

    /** A task parked: a turn may wait for an answer now, which may bring its session to rest. */
    @Override
    public void onSuspended(TaskRecord task) {
        lookAgain();
    }

    @Override
    public void onTerminal(TaskRecord task) {
        lookAgain();
    }

    /** Off the queue's thread, which a listener must not hold up: the waits read the store. */
    private void lookAgain() {
        if (!waiters.isEmpty()) {
            Thread.ofVirtual().name("stop-waiters").start(() -> waiters.forEach(waiter ->
                    scope.runIn(waiter.scope(), () -> look(waiter))));
        }
    }

    /** In the scope the wait was asked in: a session of another namespace does not exist for it. */
    private void look(Waiter waiter) {
        if (waiter.future().isDone()) {
            return;
        }
        try {
            SessionStatus status = statusReader.status(waiter.sessionId());
            if (status != SessionStatus.BUSY) {
                waiter.future().complete(status);
            }
        } catch (RuntimeException e) {
            waiter.future().completeExceptionally(e);
        }
    }
}

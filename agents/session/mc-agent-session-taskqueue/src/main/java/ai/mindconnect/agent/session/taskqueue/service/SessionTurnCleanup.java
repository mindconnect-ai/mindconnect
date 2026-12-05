package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * What the queue keeps of a session that is deleted. Before it goes, everything that works or waits
 * in it and in the sessions beneath it is stopped: the turns with their tool calls and sub-agents,
 * the tasks that close an earlier turn's calls, the reports of sub-agents in the background. The
 * deletion goes on once all of it has ended and the turns' ends are told, so whoever listens hears
 * them and nothing is left that could write. Open calls are not closed as on a stop: their messages
 * go with the session. Once the session is gone, its line of turns is forgotten.
 */
final class SessionTurnCleanup implements SessionCleanup, TaskListener {

    private static final Logger log = LoggerFactory.getLogger(SessionTurnCleanup.class);

    private final TaskQueue queue;
    private final TurnQueueing queueing;
    private final SessionStore sessionStore;
    private final Function<SessionId, List<SessionId>> childSessions;
    private final Duration stopWithin;
    /** The tasks a deletion waits for, each done once its end was heard here. */
    private final Map<String, CompletableFuture<Void>> ending = new ConcurrentHashMap<>();

    /**
     * Hears of the ends it waits for once it is added to {@code queue} as a listener, after whoever
     * tells the turns' ends.
     *
     * @param childSessions the sessions opened under a session
     * @param stopWithin    how long a deletion waits at most: longer than the queue leaves a task to stop by itself
     */
    SessionTurnCleanup(TaskQueue queue, TurnQueueing queueing, SessionStore sessionStore,
                       Function<SessionId, List<SessionId>> childSessions, Duration stopWithin) {
        this.queue = queue;
        this.queueing = queueing;
        this.sessionStore = sessionStore;
        this.childSessions = childSessions;
        this.stopWithin = stopWithin;
    }

    /** Stops what works or waits in the tree, again until nothing does: what is stopped may have started more just before. */
    @Override
    public void deleting(Session session) {
        Instant deadline = Instant.now().plus(stopWithin);
        Work work = workOf(session.id());
        while (!work.tasks().isEmpty()) {
            if (!stopped(work, deadline)) {
                log.warn("Session {} is deleted though something in it did not stop within {}; what that still writes is lost",
                        session.id().value(), stopWithin);
                return;
            }
            work = workOf(session.id());
        }
    }

    @Override
    public void deleted(Session session) {
        queueing.order().clear(session.id());
    }

    @Override
    public void onTerminal(TaskRecord task) {
        Optional.ofNullable(ending.get(task.id())).ifPresent(end -> end.complete(null));
    }

    /**
     * What has not ended in a session tree.
     *
     * @param sessions the sessions of the tree, the one at its top first
     * @param roots    the tasks to cancel, which takes the tasks under them along
     * @param tasks    every task that has not ended, the roots and those under them
     */
    private record Work(Set<SessionId> sessions, Set<String> roots, Set<String> tasks) {
    }

    private Work workOf(SessionId top) {
        Work work = new Work(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
        addSessions(top, work.sessions());
        // The reports first: one that outlived its turn would say the turn's end into its caller's session as a new turn.
        for (SessionId session : work.sessions()) {
            turnsOf(session).stream().map(BackgroundTurnReporter::reportOf).flatMap(id -> queue.get(id).stream())
                    .filter(report -> BackgroundTurnReporter.callerSessionOf(report).filter(work.sessions()::contains).isPresent())
                    .forEach(report -> addRoot(report.id(), work));
        }
        for (SessionId session : work.sessions()) {
            for (TurnId turn : turnsOf(session)) {
                addRoot(turn.value(), work);
                addRoot(TurnCloseWorker.taskId(turn.value()), work);
            }
        }
        return work;
    }

    private void addSessions(SessionId session, Set<SessionId> sessions) {
        if (sessions.add(session)) {
            childSessions.apply(session).forEach(child -> addSessions(child, sessions));
        }
    }

    /** The turns of the session something may still work for: those that have not ended, and the one that began last. */
    private Set<TurnId> turnsOf(SessionId session) {
        Set<TurnId> turns = new LinkedHashSet<>();
        queueing.turnTaskMapper().unfinishedTurns(session).stream().map(Turn::id).forEach(turns::add);
        queueing.order().lastBegun(session).ifPresent(turns::add);
        return turns;
    }

    private void addRoot(String taskId, Work work) {
        queue.get(taskId).ifPresent(task -> {
            if (!task.status().terminal()) {
                work.roots().add(taskId);
            }
            addTasks(task, work.tasks());
        });
    }

    private void addTasks(TaskRecord task, Set<String> tasks) {
        if (!task.status().terminal()) {
            tasks.add(task.id());
        }
        queue.children(task.id()).forEach(child -> addTasks(child, tasks));
    }

    /** Cancels the work and waits until all of it has ended; {@code false} when the deadline came first. */
    private boolean stopped(Work work, Instant deadline) {
        // Before the cancel, which ends what is parked at once; shared with another deletion that waits for the same.
        Map<String, CompletableFuture<Void>> ends = new LinkedHashMap<>();
        work.tasks().forEach(id -> ends.put(id, ending.computeIfAbsent(id, awaited -> new CompletableFuture<>())));
        try {
            for (SessionId session : work.sessions()) {
                // What waits for a turn would otherwise be said as a new one at its end.
                sessionStore.updateSteering(session, steering -> steering.without(waiting -> true));
            }
            for (String root : work.roots()) {
                // A sub-agent's turn was cancelled with the turn above it.
                if (queue.get(root).filter(task -> !task.cancelRequested()).isPresent()) {
                    queue.cancel(root);
                }
            }
            for (Map.Entry<String, CompletableFuture<Void>> end : ends.entrySet()) {
                if (!ended(end.getKey(), end.getValue(), deadline)) {
                    return false;
                }
            }
            return true;
        } finally {
            ends.forEach(ending::remove);
        }
    }

    /** Waits for the task's end: heard here, or read from the queue for one that ended in another process. */
    private boolean ended(String taskId, CompletableFuture<Void> end, Instant deadline) {
        while (Instant.now().isBefore(deadline)) {
            try {
                end.get(StopWaiters.RECHECK.toMillis(), TimeUnit.MILLISECONDS);
                return true;
            } catch (TimeoutException e) {
                if (queue.get(taskId).filter(task -> !task.status().terminal()).isEmpty()) {
                    return true;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while the session's turns were being stopped", e);
            } catch (ExecutionException e) {
                throw new IllegalStateException(e);     // nobody completes it that way
            }
        }
        return false;
    }
}

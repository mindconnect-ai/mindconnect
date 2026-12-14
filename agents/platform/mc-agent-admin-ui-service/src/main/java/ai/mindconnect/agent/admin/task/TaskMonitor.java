package ai.mindconnect.agent.admin.task;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.taskqueue.service.SessionTask;
import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

/**
 * The task manager behind the header's task badge: what the task queue is
 * doing right now, who it is doing it for, and the one thing an operator may
 * do about it — cancel a task of their own.
 *
 * <p>Three parts, one class because they share the snapshot:
 * <ul>
 *   <li><b>Observation.</b> A {@link TaskListener} on the queue. Every
 *       transition marks the view dirty; a short debounce turns a burst of
 *       events (a turn dispatching five tool calls) into one snapshot.</li>
 *   <li><b>Delivery.</b> Snapshots go onto a {@link Channel}; every
 *       browser tab is a subscriber with its own bounded queue — a slow tab
 *       never slows the queue, and the listener callback itself only flips
 *       a flag.</li>
 *   <li><b>Ownership.</b> A task belongs to whoever owns the session it runs
 *       for ({@code payload.sessionId} → {@link ManagedSession#userId()}); a
 *       sub-agent's session inherits its parent's user, so a whole task tree
 *       has one owner. Cancel is allowed for that user only.</li>
 * </ul>
 */
public class TaskMonitor implements TaskListener {

    private static final Logger log = LoggerFactory.getLogger(TaskMonitor.class);

    /** The board's channel in the registry — and the DOM id of the header badge. */
    public static final String CHANNEL_ID = "task-monitor";

    /** Events within this window collapse into one snapshot. */
    static final long DEBOUNCE_MS = 250;
    /** Finished tasks shown under the live ones — a glance at what just happened. */
    static final int RECENT_LIMIT = 15;
    private static final int QUERY_LIMIT = 1000;

    /** One task, resolved into words for a person: what it does and for whom. */
    public record TaskEntry(TaskRecord task, String label, String detail, String owner, SessionId sessionId) {
        public String id() { return task.id(); }
        /** The namespace the task was submitted in; empty for a task nobody stamped. */
        public Optional<ai.mindconnect.agent.scope.Namespace> namespace() {
            return namespaceOf(task);
        }
        public TaskStatus status() { return task.status(); }
        public boolean active() { return !task.status().terminal(); }
    }

    /** The whole board at one instant. */
    public record Snapshot(List<TaskEntry> active, List<TaskEntry> recent, Instant at) {
        /** The board as one namespace sees it: its own tasks, plus any nobody stamped. */
        public Snapshot in(ai.mindconnect.agent.scope.Namespace namespace) {
            if (namespace == null) return this;
            return new Snapshot(
                    active.stream().filter(v -> v.namespace().map(namespace::equals).orElse(true)).toList(),
                    recent.stream().filter(v -> v.namespace().map(namespace::equals).orElse(true)).toList(),
                    at);
        }
        /** The board with the tasks of {@code owner}'s sessions only; a task whose owner is unknown is nobody's. */
        Snapshot ownedBy(UserId owner) {
            return new Snapshot(
                    active.stream().filter(v -> owner != null && owner.value().equals(v.owner())).toList(),
                    recent.stream().filter(v -> owner != null && owner.value().equals(v.owner())).toList(),
                    at);
        }
        public int runningCount() { return count(TaskStatus.RUNNING); }
        /** Queued and due: a task set for later, such as an approval's time limit, is no work waiting. */
        public int queuedCount() {
            Instant now = Instant.now();
            return (int) active.stream().filter(v -> v.status() == TaskStatus.QUEUED && v.task().isDue(now)).count();
        }
        public int suspendedCount() { return count(TaskStatus.SUSPENDED); }
        public TaskCount taskCount() { return new TaskCount(runningCount(), queuedCount() + suspendedCount()); }
        private int count(TaskStatus status) {
            return (int) active.stream().filter(v -> v.status() == status).count();
        }
    }

    /**
     * Just the numbers on the badge — what every page render asks for.
     * Cheap on purpose: no session lookups, only the queue's own counters.
     *
     * @param waiting queued plus suspended: submitted and not yet done, but
     *                not on a thread right now either
     */
    public record TaskCount(int running, int waiting) {
        public boolean busy() { return running + waiting > 0; }
    }

    /** Why a cancel did or did not happen. */
    public enum CancelResult { CANCELLED, ALREADY_FINISHED, UNKNOWN }

    private final LocalTaskQueue queue;
    private final ManagementRuntime runtime;

    private final Channel<Snapshot> channel = new ChannelRegistry().channel(CHANNEL_ID);
    private final AtomicBoolean pending = new AtomicBoolean();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "task-monitor");
        t.setDaemon(true);
        return t;
    });

    /** Who sees whose tasks: their own, and others' only where they oversee others, as in the session dialogs. */
    private final CallerAccess callerAccess;

    /** Who asks for the badge's numbers. */
    private final CurrentCaller currentCaller;

    /** Without a scope or a namespace service (a host without namespaces) lookups run wherever the repositories are bound. */
    public TaskMonitor(LocalTaskQueue queue,
                       ManagementRuntime runtime,
                       CallerAccess callerAccess,
                       CurrentCaller currentCaller) {
        this.queue = queue;
        this.runtime = runtime;
        this.callerAccess = callerAccess;
        this.currentCaller = currentCaller;
        queue.addListener(this);
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }

    @Override public void onSubmitted(TaskRecord task) { touch(); }
    @Override public void onStarted(TaskRecord task) { touch(); }
    @Override public void onStateChanged(TaskRecord task) { touch(); }
    @Override public void onSuspended(TaskRecord task) { touch(); }
    @Override public void onWoken(TaskRecord task) { touch(); }
    @Override public void onTerminal(TaskRecord task) { touch(); }

    /**
     * Marks the board dirty and schedules one publish. Runs on the queue's
     * transition thread, so it does nothing but flip a flag — the snapshot
     * (repository lookups included) is taken on the monitor's own thread.
     */
    private void touch() {
        if (scheduler.isShutdown()) return;          // the queue outlives us on shutdown
        if (pending.compareAndSet(false, true)) {
            try {
                scheduler.schedule(this::publish, DEBOUNCE_MS, TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException e) {
                pending.set(false);                  // shut down between the check and the call
            }
        }
    }

    private void publish() {
        pending.set(false);
        try {
            channel.publish(snapshot());
        } catch (RuntimeException e) {
            log.warn("Task monitor snapshot failed: {}", e.toString());
        }
    }

    /** The badge's numbers right now, for the page render. */
    @TestOnly
    public TaskCount taskCount() {
        return taskCountOf(null, null);
    }

    /**
     * The badge's numbers as the caller of the request sees them in {@code namespace}: their own tasks, by
     * who submitted them, and everyone's where they oversee others; null counts every namespace.
     */
    public TaskCount taskCount(ai.mindconnect.agent.scope.Namespace namespace) {
        Optional<UserId> caller = currentCaller.current();
        if (caller.isEmpty()) return new TaskCount(0, 0);
        return taskCountOf(namespace, maySeeOtherUsersData(caller.get(), namespace) ? null : caller.get());
    }

    /** {@code board} as {@code viewer} sees it in {@code namespace}: their own tasks, everyone's where they oversee others. */
    public Snapshot seenBy(Snapshot board, UserId viewer, ai.mindconnect.agent.scope.Namespace namespace) {
        Snapshot in = board.in(namespace);
        return viewer != null && maySeeOtherUsersData(viewer, namespace) ? in : in.ownedBy(viewer);
    }

    private boolean maySeeOtherUsersData(UserId viewer, ai.mindconnect.agent.scope.Namespace namespace) {
        return callerAccess.maySeeOtherUsersData(viewer, namespace);
    }

    /** @param submitter null counts every user's tasks */
    private TaskCount taskCountOf(ai.mindconnect.agent.scope.Namespace namespace, UserId submitter) {
        int running = countIn(TaskStatus.RUNNING, namespace, submitter);
        int waiting = countIn(TaskStatus.QUEUED, namespace, submitter) + countIn(TaskStatus.SUSPENDED, namespace, submitter);
        return new TaskCount(running, waiting);
    }

    private int countIn(TaskStatus status, ai.mindconnect.agent.scope.Namespace namespace, UserId submitter) {
        Instant now = Instant.now();
        return (int) queue.byStatus(status, QUERY_LIMIT).stream()
                .filter(task -> status != TaskStatus.QUEUED || task.isDue(now))
                .filter(task -> namespace == null || inNamespace(task, namespace))
                .filter(task -> submitter == null || SessionTask.of(task).map(SessionTask::user)
                        .filter(submitter.value()::equals).isPresent())
                .count();
    }

    /** Whether {@code task} belongs to {@code namespace} — or to nobody, which every namespace sees. */
    static boolean inNamespace(TaskRecord task, ai.mindconnect.agent.scope.Namespace namespace) {
        return namespaceOf(task).map(namespace::equals).orElse(true);
    }

    /** The namespace the task was submitted in; empty for a task that carries none. */
    private static Optional<ai.mindconnect.agent.scope.Namespace> namespaceOf(TaskRecord task) {
        return SessionTask.of(task).map(SessionTask::namespace).map(ai.mindconnect.agent.scope.Namespace::new);
    }

    /** The board right now — for the dialog; the stream sends the same. */
    public Snapshot snapshot() {
        Map<SessionId, Optional<ManagedSession>> sessionCache = new HashMap<>();
        Map<ai.mindconnect.agent.scope.Namespace, Boolean> existing = new HashMap<>();

        List<TaskRecord> active = new ArrayList<>();
        active.addAll(queue.byStatus(TaskStatus.RUNNING, QUERY_LIMIT));
        active.addAll(queue.byStatus(TaskStatus.SUSPENDED, QUERY_LIMIT));
        active.addAll(queue.byStatus(TaskStatus.QUEUED, QUERY_LIMIT));
        active.sort(Comparator.comparing(TaskRecord::submittedAt, Comparator.nullsLast(Comparator.naturalOrder())));

        List<TaskRecord> finished = new ArrayList<>();
        finished.addAll(queue.byStatus(TaskStatus.COMPLETED, QUERY_LIMIT));
        finished.addAll(queue.byStatus(TaskStatus.FAILED, QUERY_LIMIT));
        finished.addAll(queue.byStatus(TaskStatus.CANCELLED, QUERY_LIMIT));
        finished.sort(Comparator.comparing(TaskRecord::endedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        if (finished.size() > RECENT_LIMIT) finished = finished.subList(0, RECENT_LIMIT);

        return new Snapshot(
                active.stream().map(t -> view(t, sessionCache, existing)).toList(),
                finished.stream().map(t -> view(t, sessionCache, existing)).toList(),
                Instant.now());
    }

    private TaskEntry view(TaskRecord task,
                          Map<SessionId, Optional<ManagedSession>> sessionCache,
                          Map<ai.mindconnect.agent.scope.Namespace, Boolean> existing) {
        Optional<SessionTask> known = SessionTask.of(task);
        SessionId sessionId = sessionIdOf(known);
        // The session lives in the task's namespace: look it up there, whatever namespace the
        // monitor's own thread is in. The cache stays correct because a session id is a UUID —
        // the same id in two namespaces is not a case worth a compound key.
        // A task of a namespace deleted since shows without it: no owner, agent or title.
        Optional<ManagedSession> session = sessionId == null
                ? Optional.empty()
                : sessionCache.computeIfAbsent(sessionId, id -> inScopeOf(task, existing, () -> findSession(id)));

        String label;
        String detail;
        if (known.isEmpty()) {
            label = task.type();
            detail = null;
        } else if (known.get().kind() == SessionTask.Kind.TURN) {
            String agentName = known.get().agentName();
            label = agentName == null ? "Agent turn" : agentName;
            detail = describeTurn(task, session.orElse(null));
        } else {
            String agentName = session.flatMap(found -> inScopeOf(task, existing, () -> agentNameOf(found)))
                    .orElse(null);
            label = known.get().toolName() == null ? "Tool call" : known.get().toolName();
            detail = agentName == null ? "tool call" : "tool call by " + agentName;
        }
        String owner = session.map(ManagedSession::userId).map(user -> user.value()).orElse(null);
        return new TaskEntry(task, label, detail, owner, sessionId);
    }

    private static String describeTurn(TaskRecord task, ManagedSession session) {
        StringBuilder out = new StringBuilder();
        out.append(session != null && session.parentId().isPresent() ? "sub-agent turn" : "turn");
        if (session != null) {
            session.title().filter(title -> !title.isBlank()).ifPresent(title -> out.append(" · ").append(title));
        }
        // Kept once the turn has finished, as the turn task's outcome.
        if (task.state().get("outcome") instanceof Map<?, ?> outcome && outcome.get("rounds") instanceof Number rounds) {
            out.append(" · ").append(rounds).append(rounds.intValue() == 1 ? " round" : " rounds");
        }
        return out.toString();
    }

    /**
     * Runs {@code body} as the system, bound to the namespace the task was submitted in when there is one to
     * bind — and finds nothing, without touching that namespace's stores, when it no longer exists. The board
     * holds every task, whoever's work looks it up; what a viewer is shown of it is {@link #seenBy}'s to say.
     */
    private <T> Optional<T> inScopeOf(TaskRecord task, Map<ai.mindconnect.agent.scope.Namespace, Boolean> existing,
                                      Supplier<Optional<T>> body) {
        ScopeSupplier scope = scopeSupplier().orElse(null);
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            Optional<SessionTask> stamped = SessionTask.of(task).filter(known -> known.namespace() != null);
            if (stamped.isEmpty()) return bound.isBound() ? bound.callAsSystem(body) : body.get();
            ai.mindconnect.agent.scope.Namespace namespace = new ai.mindconnect.agent.scope.Namespace(stamped.get().namespace());
            if (!existing.computeIfAbsent(namespace, this::exists)) return Optional.empty();
            return bound.runIn(ai.mindconnect.agent.scope.Scope.system(namespace), body);
        }
        return scope == null ? body.get() : scope.callAsSystem(body);
    }

    /**
     * Whether {@code namespace} is still there; without a namespace service every one is. A finished task
     * outlives the namespace it ran in, and looking its session up there would open that namespace's stores
     * again — with file persistence, its directory.
     */
    private boolean exists(ai.mindconnect.agent.scope.Namespace namespace) {
        NamespaceService namespaceService = namespaceService().orElse(null);
        if (namespaceService == null) return true;
        try {
            return namespaceService.findNamespace(namespace).isPresent();
        } catch (RuntimeException e) {
            return false;                            // unknown is not a reason to open its stores
        }
    }

    private Optional<ManagedSession> findSession(SessionId id) {
        try {
            return sessionManagement().findSession(id);
        } catch (RuntimeException e) {
            return Optional.empty();                 // one session that cannot be read does not cost the board
        }
    }

    private Optional<String> agentNameOf(ManagedSession session) {
        try {
            return sessionManagement().findAgent(session.id()).map(agent -> agent.name());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private SessionManagement sessionManagement() {
        return runtime.current().sessionManagement();
    }

    /** The session a task runs for; a task that names none, or a value that is no id, has no session. */
    private static SessionId sessionIdOf(Optional<SessionTask> task) {
        try {
            return task.map(SessionTask::sessionId).map(SessionId::of).orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Whether {@code userId} may cancel this task: their own, and not finished yet. */
    public static boolean mayCancel(TaskEntry view, String userId) {
        return view.active() && !view.task().cancelRequested()
                && view.owner() != null && view.owner().equals(userId);
    }

    /**
     * Cancels {@code taskId} on behalf of {@code userId}. The queue cascades
     * to the task's children, so cancelling a turn takes its tool calls and
     * sub-agents with it. Another user's task is answered as one that does
     * not exist, so that a task id tells nobody else whether it is there.
     */
    public CancelResult cancel(String taskId, String userId) {
        Optional<TaskRecord> record = queue.get(taskId);
        if (record.isEmpty()) return CancelResult.UNKNOWN;
        TaskEntry view = view(record.get(), new HashMap<>(), new HashMap<>());
        if (view.owner() == null || !view.owner().equals(userId)) return CancelResult.UNKNOWN;
        if (record.get().status().terminal()) return CancelResult.ALREADY_FINISHED;
        return queue.cancel(taskId) ? CancelResult.CANCELLED : CancelResult.ALREADY_FINISHED;
    }

    /**
     * Every snapshot from now on, live only: whoever subscribes already
     * shows the current board, so there is nothing to replay. The event's
     * {@code seq} is the board's own sequence.
     */
    public Subscription subscribe(Consumer<Channel.Event<Snapshot>> consumer) {
        return channel.subscribe(channel.lastSeq(), consumer);
    }

    /** Where lookups run: a task's session lives in the task's namespace, and the board shows every namespace. */
    private Optional<ScopeSupplier> scopeSupplier() {
        return runtime.find(ScopeSupplier.class);
    }

    private Optional<NamespaceService> namespaceService() {
        return runtime.find(NamespaceService.class);
    }
}

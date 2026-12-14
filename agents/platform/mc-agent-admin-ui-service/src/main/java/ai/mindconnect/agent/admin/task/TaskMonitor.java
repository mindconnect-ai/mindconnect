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
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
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

    public static final String CHANNEL_ID = "task-monitor";

    static final long DEBOUNCE_MS = 250;
    static final int RECENT_LIMIT = 15;
    private static final int QUERY_LIMIT = 1000;

    public record TaskEntry(TaskRecord task, String label, String detail, String owner, SessionId sessionId) {
        public String id() { return task.id(); }
        public Optional<ai.mindconnect.agent.scope.Namespace> namespace() {
            return namespaceOf(task);
        }
        public TaskStatus status() { return task.status(); }
        public boolean active() { return !task.status().terminal(); }
    }

    public record Snapshot(List<TaskEntry> active, List<TaskEntry> recent, Instant at) {
        public Snapshot in(ai.mindconnect.agent.scope.Namespace namespace) {
            if (namespace == null) return this;
            return new Snapshot(
                    active.stream().filter(v -> v.namespace().map(namespace::equals).orElse(true)).toList(),
                    recent.stream().filter(v -> v.namespace().map(namespace::equals).orElse(true)).toList(),
                    at);
        }
        Snapshot ownedBy(UserId owner) {
            return new Snapshot(
                    active.stream().filter(v -> owner != null && owner.value().equals(v.owner())).toList(),
                    recent.stream().filter(v -> owner != null && owner.value().equals(v.owner())).toList(),
                    at);
        }
        public int runningCount() { return count(TaskStatus.RUNNING); }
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

    public record TaskCount(int running, int waiting) {
        public boolean busy() { return running + waiting > 0; }
    }

    public enum CancelResult { CANCELLED, ALREADY_FINISHED, UNKNOWN }

    private final LocalTaskQueue queue;
    private final LocalManagementRuntime runtime;

    private final Channel<Snapshot> channel = new ChannelRegistry().channel(CHANNEL_ID);
    private final AtomicBoolean pending = new AtomicBoolean();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "task-monitor");
        t.setDaemon(true);
        return t;
    });

    private final CurrentCaller currentCaller;

    public TaskMonitor(LocalTaskQueue queue,
                       LocalManagementRuntime runtime,
                       CurrentCaller currentCaller) {
        this.queue = queue;
        this.runtime = runtime;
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

    private void touch() {
        if (scheduler.isShutdown()) return;
        if (pending.compareAndSet(false, true)) {
            try {
                scheduler.schedule(this::publish, DEBOUNCE_MS, TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException e) {
                pending.set(false);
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

    @TestOnly
    public TaskCount taskCount() {
        return taskCountOf(null, null);
    }

    public TaskCount taskCount(ai.mindconnect.agent.scope.Namespace namespace) {
        Optional<UserId> caller = currentCaller.current();
        if (caller.isEmpty()) return new TaskCount(0, 0);
        return taskCountOf(namespace, maySeeOtherUsersData(caller.get(), namespace) ? null : caller.get());
    }

    public Snapshot seenBy(Snapshot board, UserId viewer, ai.mindconnect.agent.scope.Namespace namespace) {
        Snapshot in = board.in(namespace);
        return viewer != null && maySeeOtherUsersData(viewer, namespace) ? in : in.ownedBy(viewer);
    }

    private boolean maySeeOtherUsersData(UserId viewer, ai.mindconnect.agent.scope.Namespace namespace) {
        if (viewer == null || namespace == null) return false;
        ai.mindconnect.agent.scope.Scope asked = runtime.scopeSupplier().get().withNamespace(namespace);
        return runtime.in(asked).accessGuard().allows(viewer, AccessAction.READ, AccessResource.Session.any());
    }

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

    static boolean inNamespace(TaskRecord task, ai.mindconnect.agent.scope.Namespace namespace) {
        return namespaceOf(task).map(namespace::equals).orElse(true);
    }

    private static Optional<ai.mindconnect.agent.scope.Namespace> namespaceOf(TaskRecord task) {
        return SessionTask.of(task).map(SessionTask::namespace).map(ai.mindconnect.agent.scope.Namespace::new);
    }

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
        if (task.state().get("outcome") instanceof Map<?, ?> outcome && outcome.get("rounds") instanceof Number rounds) {
            out.append(" · ").append(rounds).append(rounds.intValue() == 1 ? " round" : " rounds");
        }
        return out.toString();
    }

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

    private boolean exists(ai.mindconnect.agent.scope.Namespace namespace) {
        NamespaceService namespaceService = namespaceService().orElse(null);
        if (namespaceService == null) return true;
        try {
            return namespaceService.findNamespace(namespace).isPresent();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private Optional<ManagedSession> findSession(SessionId id) {
        try {
            return sessionManagement().findSession(id);
        } catch (RuntimeException e) {
            return Optional.empty();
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
        return runtime.sessionManagement();
    }

    private static SessionId sessionIdOf(Optional<SessionTask> task) {
        try {
            return task.map(SessionTask::sessionId).map(SessionId::of).orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static boolean mayCancel(TaskEntry view, String userId) {
        return view.active() && !view.task().cancelRequested()
                && view.owner() != null && view.owner().equals(userId);
    }

    public CancelResult cancel(String taskId, String userId) {
        Optional<TaskRecord> record = queue.get(taskId);
        if (record.isEmpty()) return CancelResult.UNKNOWN;
        TaskEntry view = view(record.get(), new HashMap<>(), new HashMap<>());
        if (view.owner() == null || !view.owner().equals(userId)) return CancelResult.UNKNOWN;
        if (record.get().status().terminal()) return CancelResult.ALREADY_FINISHED;
        return queue.cancel(taskId) ? CancelResult.CANCELLED : CancelResult.ALREADY_FINISHED;
    }

    public Subscription subscribe(Consumer<Channel.Event<Snapshot>> consumer) {
        return channel.subscribe(channel.lastSeq(), consumer);
    }

    private Optional<ScopeSupplier> scopeSupplier() {
        return runtime.find(ScopeSupplier.class);
    }

    private Optional<NamespaceService> namespaceService() {
        return runtime.find(NamespaceService.class);
    }
}

package ai.mindconnect.agent.admin.task;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.taskqueue.service.SessionTask;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

/**
 * The task board as read from the queue: each task labelled from its session and owned by the
 * session's user, read as the system of the task's namespace.
 */
class TaskBoardReader {

    private final LocalTaskQueue queue;
    private final LocalManagementRuntime runtime;

    TaskBoardReader(LocalTaskQueue queue, LocalManagementRuntime runtime) {
        this.queue = queue;
        this.runtime = runtime;
    }

    TaskMonitor.Snapshot snapshot() {
        Map<SessionId, Optional<ManagedSession>> sessionCache = new HashMap<>();
        Map<ai.mindconnect.agent.scope.Namespace, Boolean> existing = new HashMap<>();

        List<TaskRecord> active = new ArrayList<>();
        active.addAll(queue.byStatus(TaskStatus.RUNNING, TaskMonitor.QUERY_LIMIT));
        active.addAll(queue.byStatus(TaskStatus.SUSPENDED, TaskMonitor.QUERY_LIMIT));
        active.addAll(queue.byStatus(TaskStatus.QUEUED, TaskMonitor.QUERY_LIMIT));
        active.sort(Comparator.comparing(TaskRecord::submittedAt, Comparator.nullsLast(Comparator.naturalOrder())));

        List<TaskRecord> finished = new ArrayList<>();
        finished.addAll(queue.byStatus(TaskStatus.COMPLETED, TaskMonitor.QUERY_LIMIT));
        finished.addAll(queue.byStatus(TaskStatus.FAILED, TaskMonitor.QUERY_LIMIT));
        finished.addAll(queue.byStatus(TaskStatus.CANCELLED, TaskMonitor.QUERY_LIMIT));
        finished.sort(Comparator.comparing(TaskRecord::endedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        if (finished.size() > TaskMonitor.RECENT_LIMIT) finished = finished.subList(0, TaskMonitor.RECENT_LIMIT);

        return new TaskMonitor.Snapshot(
                active.stream().map(t -> view(t, sessionCache, existing)).toList(),
                finished.stream().map(t -> view(t, sessionCache, existing)).toList(),
                Instant.now());
    }

    TaskMonitor.TaskEntry entryOf(TaskRecord task) {
        return view(task, new HashMap<>(), new HashMap<>());
    }

    private TaskMonitor.TaskEntry view(TaskRecord task,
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
        return new TaskMonitor.TaskEntry(task, label, detail, owner, sessionId);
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

    private Optional<ScopeSupplier> scopeSupplier() {
        return runtime.find(ScopeSupplier.class);
    }

    private Optional<NamespaceService> namespaceService() {
        return runtime.find(NamespaceService.class);
    }
}

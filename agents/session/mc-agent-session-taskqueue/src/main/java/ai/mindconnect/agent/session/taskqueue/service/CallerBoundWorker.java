package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs a task as whoever submitted it: in their namespace and as the user
 * who acted. A task runs on a worker's thread, maybe in another process,
 * where nobody is "current": both travel in the task's payload and are
 * bound here, around everything the worker does — stores, resolvers and
 * hooks included. While it runs, the task is known on its thread ({@link #runningTask}).
 */
final class CallerBoundWorker implements TaskWorker {

    /** The payload key every task of the turn service carries its namespace under. */
    static final String NAMESPACE = "namespace";
    /** The payload key of the user who acted when the task's turn was submitted; absent where nobody was known. */
    static final String USER = "user";
    /**
     * The payload key of what else the caller's scope carried — a host's own
     * attributes, such as the organisation a user works in; absent where
     * there were none. Text by text, so a task store keeps them as they are.
     * The token's groups are not among them: they travel under {@link #TOKEN_GROUPS}.
     */
    static final String ATTRIBUTES = "attributes";
    /**
     * The payload key of the groups of the caller's verified token ({@link TokenGroupAttribute}): {@code names},
     * a list, and {@code expiresAt}, the token's expiry (ISO-8601); absent where there were none. A task that
     * runs after the expiry runs without them, and so does one stored before they travelled here.
     */
    static final String TOKEN_GROUPS = "tokenGroups";
    private static final String NAMES = "names";
    private static final String EXPIRES_AT = "expiresAt";

    private static final ThreadLocal<String> RUNNING = new ThreadLocal<>();

    private final TaskWorker worker;
    private final ScopeSupplier scope;

    CallerBoundWorker(TaskWorker worker, ScopeSupplier scope) {
        this.worker = worker;
        this.scope = scope;
    }

    /** Who is submitting right now, as the entries a new task's payload carries. */
    static Map<String, Object> caller(ScopeSupplier scope) {
        Map<String, Object> caller = new LinkedHashMap<>();
        Scope current = scope.get();
        caller.put(NAMESPACE, current.namespace().value());
        current.userIfAny().ifPresent(user -> caller.put(USER, user.value()));
        Map<String, String> attributes = TokenGroupAttribute.without(current).attributes();
        if (!attributes.isEmpty()) {
            caller.put(ATTRIBUTES, Map.copyOf(attributes));
        }
        List<String> groups = TokenGroupAttribute.namesOf(current);
        if (!groups.isEmpty()) {
            caller.put(TOKEN_GROUPS, Map.of(NAMES, groups,
                    EXPIRES_AT, TokenGroupAttribute.expiryOf(current).orElseThrow().toString()));
        }
        return caller;
    }

    /** The caller of a task, for the tasks it submits: a tool call and a sub-agent's turn act as their turn does. */
    static Map<String, Object> callerOf(TaskRecord task) {
        Map<String, Object> caller = new LinkedHashMap<>();
        caller.put(NAMESPACE, task.payload().get(NAMESPACE));
        if (task.payload().get(USER) != null) {
            caller.put(USER, task.payload().get(USER));
        }
        if (task.payload().get(ATTRIBUTES) != null) {
            caller.put(ATTRIBUTES, task.payload().get(ATTRIBUTES));
        }
        if (task.payload().get(TOKEN_GROUPS) != null) {
            caller.put(TOKEN_GROUPS, task.payload().get(TOKEN_GROUPS));
        }
        return caller;
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) throws Exception {
        RUNNING.set(taskContext.task().id());
        try {
            return scope.callIn(scopeOf(taskContext.task()), () -> worker.execute(taskContext));
        } finally {
            RUNNING.remove();
        }
    }

    /** The id of the task the current thread runs; empty outside any. */
    static Optional<String> runningTask() {
        return Optional.ofNullable(RUNNING.get());
    }

    /**
     * The scope the task was submitted in: its namespace, the user who acted, the caller's attributes, and the
     * token's groups while the token has not expired. Groups an older task kept among the attributes, comma-joined
     * and without an expiry, are left behind.
     */
    static Scope scopeOf(TaskRecord task) {
        if (!(task.payload().get(NAMESPACE) instanceof String namespace)) {
            throw new IllegalStateException("Task " + task.id() + " carries no namespace");
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        if (task.payload().get(ATTRIBUTES) instanceof Map<?, ?> carried) {
            carried.forEach((key, value) -> attributes.put(String.valueOf(key), String.valueOf(value)));
        }
        Scope scope = TokenGroupAttribute.without(new Scope(new Namespace(namespace),
                task.payload().get(USER) instanceof String user ? UserId.of(user) : null, attributes));
        return task.payload().get(TOKEN_GROUPS) instanceof Map<?, ?> groups ? withTokenGroups(scope, groups) : scope;
    }

    private static Scope withTokenGroups(Scope scope, Map<?, ?> groups) {
        if (!(groups.get(NAMES) instanceof List<?> names) || !(groups.get(EXPIRES_AT) instanceof String expiresAt)) {
            return scope;
        }
        try {
            return TokenGroupAttribute.carry(scope, names.stream().map(String::valueOf).toList(), Instant.parse(expiresAt));
        } catch (DateTimeParseException e) {
            return scope;
        }
    }
}

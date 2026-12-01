package ai.mindconnect.agent.management.builder;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.management.retention.SessionRetentionPlugin;
import ai.mindconnect.agent.management.retention.SessionRetentionSweep;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs the session retention once an hour in every namespace, as a task on the turns' queue: one
 * at the start, then each sweep queues the next for the following hour. Each task carries its
 * namespace and sweeps in it alone. Its id names the namespace and the hour, so a runtime started
 * again — the next process over the same data directory — queues nothing that is already there,
 * and a queue on files runs a sweep that fell due while no process ran with the next one that does.
 * Nothing is queued where no retention holds, or where the installation was built without the
 * retention plugin. The next hour's task is queued whatever the sweep does: a task runs once, so a
 * sweep that fails would otherwise end the chain of its namespace until the next start.
 */
final class SessionRetentionSchedule implements TaskWorker {

    static final String TYPE = "session-retention";
    private static final String NAMESPACE = "namespace";

    private final TaskQueue queue;
    private final ScopeSupplier scope;
    private final PluginRegistry registry;

    private SessionRetentionSchedule(TaskQueue queue, ScopeSupplier scope, PluginRegistry registry) {
        this.queue = queue;
        this.scope = scope;
        this.registry = registry;
    }

    /**
     * Puts the sweep of every namespace the installation knows on the queue, and that of a namespace
     * first used later when it is; a runtime that runs no workers queues them for one that does.
     */
    static void prepare(PluginRegistry registry, ScopeSupplier scope, Namespace startup) {
        if (!SessionRetentionPlugin.retention(registry).isPositive()) {
            return;
        }
        Set<Namespace> known = new LinkedHashSet<>();
        known.add(startup);
        StartupScope.run(scope, startup, () -> registry.find(NamespaceService.class).ifPresent(namespaces ->
                namespaces.all().stream().map(NamespaceDefinition::id).forEach(known::add)));
        TaskQueue queue = registry.get(TaskQueue.class);
        SessionRetentionSchedule schedule = new SessionRetentionSchedule(queue, scope, registry);
        if (registry.setting(TaskQueuePlugin.RUN_WORKERS)) {
            queue.register(TYPE, schedule);
        }
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            bound.onBind(new NamespaceFirstUse("Scheduling the session retention", schedule::sweepNow));
        }
        known.forEach(schedule::sweepNow);
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) throws Exception {
        Namespace namespace = new Namespace((String) taskContext.task().payload().get(NAMESPACE));
        Instant now = Instant.now();
        try {
            scope.callIn(Scope.of(namespace), () -> registry.get(SessionRetentionSweep.class).sweep(now));
        } finally {
            Instant nextHour = now.truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
            queue.submit(submission(namespace, nextHour).after(Duration.between(now, nextHour)));
        }
        return TaskOutcome.done("");
    }

    private void sweepNow(Namespace namespace) {
        queue.submit(submission(namespace, Instant.now()));
    }

    /** The sweep of {@code namespace} in the hour {@code at} lies in. */
    private static TaskSubmission submission(Namespace namespace, Instant at) {
        long hour = at.getEpochSecond() / Duration.ofHours(1).toSeconds();
        return TaskSubmission.of(TYPE, Map.of(NAMESPACE, namespace.value()))
                .withId(TYPE + "/" + namespace.value() + "/" + hour);
    }
}

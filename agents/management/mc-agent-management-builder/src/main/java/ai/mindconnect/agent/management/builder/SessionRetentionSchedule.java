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
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * Runs the session retention once an hour in every namespace, as a task on the turns' queue: one
 * at the start, then each sweep queues the next for the following hour. Its id names the namespace
 * and the hour, so a runtime started again queues nothing that is already there. The next hour's
 * task is queued whatever the sweep does: a task runs once, so a sweep that fails would otherwise
 * end the chain of its namespace until the next start.
 */
final class SessionRetentionSchedule implements Plugin, TaskWorker {

    static final String TYPE = "session-retention";
    private static final String NAMESPACE = "namespace";

    private final ThreadBoundScopeSupplier scope;
    private final Namespace startup;
    private PluginRegistry registry;

    SessionRetentionSchedule(ThreadBoundScopeSupplier scope, Namespace startup) {
        this.scope = scope;
        this.startup = startup;
    }

    @Override
    public String name() {
        return "session-retention-schedule";
    }

    @Override
    public void install(PluginRegistry registry) {
        this.registry = registry;
        registry.after(RegistryHook.START, RegistryHook.working(this::takeUpWork));
    }

    /**
     * Puts the sweep of every namespace the installation knows on the queue, and that of a namespace
     * first used later when it is; a runtime that runs no workers queues them for one that does.
     * Nothing where no sweep is installed or no retention is set.
     */
    private void takeUpWork() {
        if (!registry.provides(SessionRetentionSweep.class) || !SessionRetentionPlugin.retention(registry).isPositive()) {
            return;
        }
        Set<Namespace> known = new LinkedHashSet<>();
        known.add(startup);
        StartupScope.run(scope, startup, () -> registry.find(NamespaceService.class).ifPresent(namespaces ->
                namespaces.getNamespaces().stream().map(NamespaceDefinition::id).forEach(known::add)));
        if (registry.getSetting(TaskQueuePlugin.RUN_WORKERS)) {
            registry.get(TaskQueue.class).register(TYPE, this);
        }
        scope.onBind(new NamespaceFirstUse("Scheduling the session retention", this::sweepNow));
        known.forEach(this::sweepNow);
    }

    @Override
    public TaskOutcome execute(TaskContext taskContext) throws Exception {
        Namespace namespace = new Namespace((String) taskContext.task().payload().get(NAMESPACE));
        Instant now = Instant.now();
        try {
            scope.callIn(Scope.system(namespace), () -> registry.get(SessionRetentionSweep.class).sweep(now));
        } finally {
            Instant nextHour = now.truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(1));
            registry.get(TaskQueue.class).submit(submission(namespace, nextHour).after(Duration.between(now, nextHour)));
        }
        return TaskOutcome.done("");
    }

    private void sweepNow(Namespace namespace) {
        registry.get(TaskQueue.class).submit(submission(namespace, Instant.now()));
    }

    /** The sweep of {@code namespace} in the hour {@code at} lies in. */
    private static TaskSubmission submission(Namespace namespace, Instant at) {
        long hour = at.getEpochSecond() / Duration.ofHours(1).toSeconds();
        return TaskSubmission.of(TYPE, Map.of(NAMESPACE, namespace.value()))
                .withId(TYPE + "/" + namespace.value() + "/" + hour);
    }
}

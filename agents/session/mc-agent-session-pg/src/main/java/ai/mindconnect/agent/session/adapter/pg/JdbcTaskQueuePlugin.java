package ai.mindconnect.agent.session.adapter.pg;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import javax.sql.DataSource;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.jdbc.JdbcSharedStateStore;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

/**
 * The turns' tasks in the database, which several nodes share, each claiming with a lease; and what they
 * share, each session's line of turns, beside them — a restart that kept the turns must not forget their
 * order. Provided only where {@link InstallationSetting#taskQueuePersistence} says {@code postgres}, on the
 * runtime's {@link DataSource}; the queue is closed with the registry.
 */
public final class JdbcTaskQueuePlugin implements Plugin {

    /** The name this node claims tasks under; blank for the host name and the process id. */
    public static final Setting<String> NODE_ID = Setting.text("task-queue.node-id",
            "the name this node claims the turns' tasks in the database under; blank for host name and process id")
            .defaultsTo("");

    /** How long a claimed task stays this node's without a sign of life before another node may take it. */
    public static final Setting<Duration> LEASE = Setting.duration("task-queue.lease",
            "how long a task in the database stays claimed without a sign of life from its node, e.g. 30s")
            .defaultsTo(Duration.ofSeconds(30));

    private LocalTaskQueue queue;

    @Override
    public String name() {
        return "task-queue-jdbc";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(JsonMapperFactory.class);
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(NODE_ID, LEASE);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        if (!InstallationSetting.POSTGRES.equals(InstallationSetting.taskQueuePersistence(registry))) {
            return;
        }
        registry.provide(TaskQueue.class, () -> {
            String nodeId = registry.getSetting(NODE_ID).isBlank() ? defaultNodeId() : registry.getSetting(NODE_ID);
            JdbcTaskStore store = new JdbcTaskStore(registry.get(DataSource.class), nodeId,
                    registry.getSetting(LEASE), registry.get(JsonMapperFactory.class)).initSchema();
            queue = TaskQueuePlugin.localQueue(store, registry);
            return queue;
        });
        registry.provide(SharedStateStore.class, () -> new JdbcSharedStateStore(registry.get(DataSource.class),
                registry.get(JsonMapperFactory.class)).initSchema());
    }

    private void close() {
        if (queue != null) {
            queue.close();
        }
    }

    private static String defaultNodeId() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "node";
        }
        return host + "-" + ProcessHandle.current().pid();
    }
}

package ai.mindconnect.agent.session.taskqueue.adapter.file;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.file.FileSharedStateStore;
import ai.mindconnect.taskqueue.file.FileTaskStore;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

/**
 * The turns' tasks on files under the data directory, in place of the queue in memory: a turn
 * that waits for an approval, or is queued behind another, is still there after a restart, and
 * so is the order of a session's turns.
 *
 * <p>Each directory under {@code <data.base-dir>/task-queue} is held by its {@code .lock}: one
 * process per data directory.
 *
 * <p>Finished task trees are purged after {@link InstallationSetting#TASK_QUEUE_RETENTION}, also
 * once at start: the store reads every task file when it opens.
 *
 * <p>Provides the queue only where {@link InstallationSetting#taskQueuePersistence} says {@code file}.
 */
public final class FileTaskQueuePlugin implements Plugin {

    private FileTaskStore fileTaskStore;
    private FileSharedStateStore sharedState;
    private LocalTaskQueue queue;

    @Override
    public String name() {
        return "task-queue-file";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(JsonMapperFactory.class);
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY, InstallationSetting.TASK_QUEUE_RETENTION,
                InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, InstallationSetting.TASK_QUEUE_CANCEL_GRACE);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        if (!InstallationSetting.FILE.equals(InstallationSetting.taskQueuePersistence(registry))) {
            return;
        }
        // Made on first use, when the data directory and the mapper's modules are known.
        registry.provide(TaskQueue.class, () -> {
            fileTaskStore = new FileTaskStore(directory(registry).resolve("tasks"), registry.get(JsonMapperFactory.class));
            Duration retention = registry.getSetting(InstallationSetting.TASK_QUEUE_RETENTION);
            if (retention.isPositive()) {
                // Once here as well: the queue first purges after its first maintenance interval, which a
                // process started for one command does not live to see.
                fileTaskStore.purgeTerminal(Instant.now().minus(retention));
            }
            queue = new LocalTaskQueue(fileTaskStore).withRetention(retention)
                    .withMaintenanceInterval(registry.getSetting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL))
                    .withCancelGrace(registry.getSetting(InstallationSetting.TASK_QUEUE_CANCEL_GRACE));
            return queue;
        });
        registry.provide(SharedStateStore.class, () -> {
            sharedState = new FileSharedStateStore(directory(registry).resolve("shared-state"),
                    registry.get(JsonMapperFactory.class));
            return sharedState;
        });
    }

    /** The queue's workers stop first, then the directories are let go for the next process. */
    private void close() {
        if (queue != null) queue.close();
        if (fileTaskStore != null) fileTaskStore.close();
        if (sharedState != null) sharedState.close();
    }

    private static Path directory(PluginRegistry registry) {
        return registry.getSetting(InstallationSetting.DATA_DIRECTORY).resolve("task-queue");
    }
}

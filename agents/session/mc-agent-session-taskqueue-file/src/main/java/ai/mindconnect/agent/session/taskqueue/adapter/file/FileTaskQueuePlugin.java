package ai.mindconnect.agent.session.taskqueue.adapter.file;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.file.FileSharedStateStore;
import ai.mindconnect.taskqueue.file.FileTaskStore;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

/**
 * The turns' tasks on files under the data directory, in place of the queue in memory: a turn
 * that waits for an approval, or is queued behind another, is still there after a restart, and
 * so is the order of a session's turns. Installed beside {@code FileSessionRepositoryPlugin}, it
 * makes a runtime on files durable as a whole.
 *
 * <p>On disk: {@code <data.base-dir>/task-queue/tasks/<task id>.json} and
 * {@code <data.base-dir>/task-queue/shared-state/<id>.json}, each directory held by its
 * {@code .lock} — one process per data directory. A turn that was mid model call when the
 * process stopped is failed when the next one starts (see {@link FileTaskStore}).
 *
 * <p>A finished task tree is removed {@link #RETENTION} after it ended: the store reads every
 * task file when it opens, so a program started per command would otherwise get slower with
 * its history.
 */
public final class FileTaskQueuePlugin implements Plugin {

    /**
     * How long a finished task tree stays readable. What reads one is short-lived — the caller of a
     * turn reading its outcome, a woken report of a background sub-agent — except the walk along a
     * session's line of turns, which passes a turn withdrawn while it waited only as long as the
     * turn before it still waits: an approval does so up to its time limit, 10 minutes by default.
     */
    static final Duration RETENTION = Duration.ofHours(1);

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
        return List.of(InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Made on first use, when the data directory and the mapper's modules are known.
        registry.provide(TaskQueue.class, () -> {
            fileTaskStore = new FileTaskStore(directory(registry).resolve("tasks"), registry.get(JsonMapperFactory.class));
            // Once here as well: the queue first purges after its first maintenance interval, which a
            // process started for one command does not live to see.
            fileTaskStore.purgeTerminal(Instant.now().minus(RETENTION));
            queue = new LocalTaskQueue(fileTaskStore).withRetention(RETENTION);
            return queue;
        });
        registry.provide(SharedStateStore.class, () -> {
            sharedState = new FileSharedStateStore(directory(registry).resolve("shared-state"),
                    registry.get(JsonMapperFactory.class));
            return sharedState;
        });
    }

    /** The queue's workers stop first, then the directories are let go for the next process. */
    @Override
    public void close() {
        if (queue != null) queue.close();
        if (fileTaskStore != null) fileTaskStore.close();
        if (sharedState != null) sharedState.close();
    }

    private static Path directory(PluginRegistry registry) {
        return registry.setting(InstallationSetting.DATA_DIRECTORY).resolve("task-queue");
    }
}

package ai.mindconnect.agent.session.taskqueue.adapter.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;

/** The plugin puts the queue and the shared state under the data directory, and lets go of it on close. */
class FileTaskQueuePluginTest {

    @TempDir
    Path directory;

    private PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.set(InstallationSetting.DATA_DIRECTORY, directory);
        registry.set(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE);
        registry.add(new JacksonPlugin());
        registry.add(new FileTaskQueuePlugin());
        registry.start();
        return registry;
    }

    @Test
    void tasks_and_shared_state_land_under_the_data_directory_and_the_next_registry_reads_them() {
        PluginRegistry before = registry();
        String id = before.get(TaskQueue.class).submit(TaskSubmission.of("nobody-runs-this", Map.of()));
        before.get(SharedStateStore.class).put("session-turns:default:s-1", "last", "turn-1");
        before.close();

        assertThat(directory.resolve("task-queue/tasks/" + id + ".json")).exists();
        assertThat(directory.resolve("task-queue/tasks/.lock")).exists();
        assertThat(directory.resolve("task-queue/shared-state")).isDirectoryContaining("glob:**.json");

        PluginRegistry after = registry();
        assertThat(after.get(TaskQueue.class).get(id)).hasValueSatisfying(task ->
                assertThat(task.status()).isEqualTo(TaskStatus.QUEUED));
        assertThat(after.get(SharedStateStore.class).get("session-turns:default:s-1", "last")).contains("turn-1");
        after.close();
    }
}

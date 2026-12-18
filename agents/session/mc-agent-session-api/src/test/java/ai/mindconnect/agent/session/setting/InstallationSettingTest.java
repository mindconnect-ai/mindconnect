package ai.mindconnect.agent.session.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * Where the uploads and the turns' tasks go when nobody says, and the keys and values of an earlier
 * release that still say it.
 */
class InstallationSettingTest {

    @Test
    void an_installation_in_postgres_keeps_its_uploads_in_the_database() {
        assertThat(InstallationSetting.fileStorePersistence(registry(Map.of("persistence", "postgres"))))
                .isEqualTo("postgres");
    }

    @Test
    void an_installation_on_files_or_in_memory_keeps_its_uploads_on_files() {
        assertThat(InstallationSetting.fileStorePersistence(registry(Map.of("persistence", "file"))))
                .isEqualTo("file");
        assertThat(InstallationSetting.fileStorePersistence(registry(Map.of("persistence", "memory"))))
                .isEqualTo("file");
        assertThat(InstallationSetting.fileStorePersistence(registry(Map.of()))).isEqualTo("file");
    }

    @Test
    void a_store_that_is_named_wins_over_the_persistence() {
        assertThat(InstallationSetting.fileStorePersistence(
                registry(Map.of("persistence", "postgres", "file-store.persistence", "file"))))
                .isEqualTo("file");
    }

    @Test
    void the_former_key_and_value_of_the_file_store_still_work() {
        assertThat(InstallationSetting.fileStorePersistence(
                registry(Map.of("persistence", "postgres", "file-store.backend", "filesystem"))))
                .isEqualTo("file");
        assertThat(InstallationSetting.fileStorePersistence(
                registry(Map.of("file-store.backend", "postgres", "file-store.persistence", "file"))))
                .as("the new key wins").isEqualTo("file");
    }

    @Test
    void a_file_store_in_memory_is_refused_naming_what_exists() {
        PluginRegistry registry = registry(Map.of("file-store.persistence", "memory"));
        assertThatThrownBy(() -> InstallationSetting.fileStorePersistence(registry))
                .hasMessageContaining("file-store.persistence").hasMessageContaining("file, postgres");
    }

    @Test
    void the_task_queue_stays_in_memory_whatever_the_persistence_says() {
        assertThat(registry(Map.of("persistence", "postgres")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .isEqualTo("memory");
        assertThat(registry(Map.of("persistence", "file")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .isEqualTo("memory");
    }

    @Test
    void the_task_queue_of_a_program_that_sets_none_is_in_memory_whatever_the_persistence() {
        assertThat(InstallationSetting.taskQueuePersistence(registry(Map.of()))).isEqualTo("memory");
        assertThat(InstallationSetting.taskQueuePersistence(registry(Map.of("persistence", "file"))))
                .isEqualTo("memory");
        assertThat(InstallationSetting.taskQueuePersistence(registry(Map.of("task-queue.persistence", "file"))))
                .isEqualTo("file");
        assertThat(InstallationSetting.taskQueuePersistence(registry(Map.of("persistence", "memory"))))
                .isEqualTo("memory");
        assertThat(InstallationSetting.taskQueuePersistence(registry(Map.of("persistence", "postgres"))))
                .isEqualTo("memory");
        assertThat(InstallationSetting.taskQueuePersistence(
                registry(Map.of("persistence", "postgres", "task-queue.store", "jdbc")))).isEqualTo("postgres");
    }

    @Test
    void the_task_queue_is_read_under_its_new_key_its_former_key_and_its_former_value() {
        assertThat(registry(Map.of("task-queue.persistence", "file")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .isEqualTo("file");
        assertThat(registry(Map.of("task-queue.store", "file")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .as("the former key").isEqualTo("file");
        assertThat(registry(Map.of("task-queue.store", "jdbc")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .as("the former key and value").isEqualTo("postgres");
        assertThat(registry(Map.of("task-queue.persistence", "JDBC")).getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .as("the former value under the new key").isEqualTo("postgres");
        assertThat(registry(Map.of("task-queue.store", "jdbc", "task-queue.persistence", "memory"))
                .getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE)).as("the new key wins").isEqualTo("memory");
    }

    @Test
    void a_task_queue_of_no_kind_there_is_is_refused() {
        PluginRegistry registry = registry(Map.of("task-queue.persistence", "redis"));
        assertThatThrownBy(() -> registry.getSetting(InstallationSetting.TASK_QUEUE_PERSISTENCE))
                .hasMessageContaining("only for file, memory, postgres");
    }

    private static PluginRegistry registry(Map<String, String> properties) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(properties.get(key)));
        return registry;
    }
}

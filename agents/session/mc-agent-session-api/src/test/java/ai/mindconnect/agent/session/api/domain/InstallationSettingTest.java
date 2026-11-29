package ai.mindconnect.agent.session.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.SettingSource;

/** Where the uploads go when nobody says: where the rest of the installation is kept. */
class InstallationSettingTest {

    @Test
    void an_installation_in_postgres_keeps_its_uploads_in_the_database() {
        assertThat(InstallationSetting.fileStoreBackend(registry(Map.of("persistence", "postgres"))))
                .isEqualTo("postgres");
    }

    @Test
    void an_installation_on_files_keeps_its_uploads_on_the_filesystem() {
        assertThat(InstallationSetting.fileStoreBackend(registry(Map.of("persistence", "file"))))
                .isEqualTo("filesystem");
        assertThat(InstallationSetting.fileStoreBackend(registry(Map.of()))).isEqualTo("filesystem");
    }

    @Test
    void a_backend_that_is_named_wins_over_the_persistence() {
        assertThat(InstallationSetting.fileStoreBackend(
                registry(Map.of("persistence", "postgres", "file-store.backend", "filesystem"))))
                .isEqualTo("filesystem");
    }

    private static PluginRegistry registry(Map<String, String> properties) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(properties.get(key)));
        return registry;
    }
}

package ai.mindconnect.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.plugin.setting.DefaultValue;
import ai.mindconnect.plugin.setting.Formerly;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Secret;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingPrefix;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;

class SettingServiceTest {

    @SettingPrefix("pool")
    record PoolSetting(String url, Secret password, @DefaultValue("10") int poolSize, @Formerly("pool.wait") Duration timeout,
                       Path directory, boolean shared, List<String> hosts, Persistence kind) {
    }

    private static SettingService settingsOf(Map<String, String> source) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> SettingSource.of(source));
        return registry.get(SettingService.class);
    }

    @Test
    void reads_every_component_under_prefix_and_kebab_case_key() {
        PoolSetting pool = settingsOf(Map.of("pool.url", "jdbc:x", "pool.password", "s3cret", "pool.pool-size", "3",
                "pool.timeout", "20s", "pool.directory", "/tmp/x", "pool.shared", "true", "pool.hosts", "a, b,,c",
                "pool.kind", "Postgres")).get(PoolSetting.class);

        assertThat(pool).isEqualTo(new PoolSetting("jdbc:x", Secret.of("s3cret"), 3, Duration.ofSeconds(20),
                Path.of("/tmp/x"), true, List.of("a", "b", "c"), Persistence.POSTGRES));
        assertThat(pool.password()).hasToString("******");
    }

    @Test
    void an_unset_component_is_its_default_else_null_or_zero() {
        PoolSetting pool = settingsOf(Map.of()).get(PoolSetting.class);

        assertThat(pool.poolSize()).isEqualTo(10);
        assertThat(pool.url()).isNull();
        assertThat(pool.shared()).isFalse();
    }

    @Test
    void a_named_lookup_falls_back_component_by_component() {
        SettingService settings = settingsOf(Map.of("pool.url", "jdbc:default", "pool.traces.url", "jdbc:traces",
                "pool.pool-size", "4", "pool.wait", "1m"));

        PoolSetting traces = settings.get(PoolSetting.class, "traces");

        assertThat(traces.url()).isEqualTo("jdbc:traces");
        assertThat(traces.poolSize()).isEqualTo(4);
        assertThat(traces.timeout()).as("the former key of the unnamed one").isEqualTo(Duration.ofMinutes(1));
        assertThat(settings.get(PoolSetting.class).url()).isEqualTo("jdbc:default");
    }

    @Test
    void a_value_set_in_code_wins_over_the_source_and_leaves_null_components_alone() {
        SettingService settings = settingsOf(Map.of("pool.url", "jdbc:source", "pool.pool-size", "4"));

        settings.set(new PoolSetting("jdbc:code", null, 7, null, null, false, null, null));
        settings.set("traces", new PoolSetting(null, null, 2, null, null, false, null, Persistence.MEMORY));

        assertThat(settings.get(PoolSetting.class).url()).isEqualTo("jdbc:code");
        assertThat(settings.get(PoolSetting.class).poolSize()).isEqualTo(7);
        assertThat(settings.get(PoolSetting.class, "traces").url()).isEqualTo("jdbc:code");
        assertThat(settings.get(PoolSetting.class, "traces").kind()).isEqualTo(Persistence.MEMORY);
    }

    @Test
    void the_persistence_of_a_store_follows_the_installation_and_the_former_key() {
        assertThat(settingsOf(Map.of()).get(PersistenceSetting.class, "sessions").kind()).isEqualTo(Persistence.FILE);
        assertThat(settingsOf(Map.of("persistence", "postgres")).get(PersistenceSetting.class, "sessions").kind())
                .isEqualTo(Persistence.POSTGRES);
        SettingService mixed = settingsOf(Map.of("persistence.kind", "memory", "persistence.llm-traces.kind", "postgres",
                "persistence.llm-traces.datasource", "traces"));
        assertThat(mixed.get(PersistenceSetting.class, "sessions")).isEqualTo(PersistenceSetting.of(Persistence.MEMORY));
        assertThat(mixed.get(PersistenceSetting.class, "llm-traces"))
                .isEqualTo(PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"));
    }

    @Test
    void the_keys_read_are_known_to_the_registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        SettingService settings = registry.get(SettingService.class);

        settings.get(PersistenceSetting.class, "sessions");

        assertThat(settings.settings(PersistenceSetting.class, "sessions")).extracting(Setting::key)
                .containsExactly("persistence.sessions.kind", "persistence.kind", "persistence.sessions.datasource",
                        "persistence.datasource");
        assertThat(registry.settings()).extracting(Setting::key)
                .contains("persistence.sessions.kind", "persistence.kind", "persistence.datasource");
        assertThat(registry.settings()).filteredOn(setting -> setting.key().equals("persistence.kind"))
                .flatExtracting(Setting::formerKeys).containsExactly("persistence");
    }

    @Test
    void text_that_cannot_be_read_and_a_record_without_prefix_are_refused() {
        assertThatThrownBy(() -> settingsOf(Map.of("pool.kind", "tape")).get(PoolSetting.class))
                .hasMessageContaining("pool.kind").hasMessageContaining("memory, file, postgres");
        assertThatThrownBy(() -> settingsOf(Map.of()).get(String.class)).isInstanceOf(IllegalArgumentException.class);
    }
}

package ai.mindconnect.jdbc.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.ServiceLoader;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.SettingSource;
import ai.mindconnect.plugin.Secret;
import ai.mindconnect.plugin.SettingService;

class HikariDataSourcePluginTest {

    private static PluginRegistry registry(Map<String, String> source) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> SettingSource.of(source));
        return registry;
    }

    @Test
    void is_found_through_the_service_loader() {
        assertThat(ServiceLoader.load(Plugin.class).stream().map(ServiceLoader.Provider::type))
                .contains(HikariDataSourcePlugin.class);
    }

    @Test
    void the_default_data_source_is_also_read_under_the_former_postgres_keys() {
        SettingService settings = registry(Map.of("postgres.url", "jdbc:postgresql://db/app", "postgres.username", "app",
                "postgres.password", "pw", "postgres.pool-size", "4")).get(SettingService.class);

        assertThat(settings.get(DataSourceSetting.class))
                .isEqualTo(new DataSourceSetting("jdbc:postgresql://db/app", "app", new Secret("pw"), 4));
        assertThat(settings.get(DataSourceSetting.class).toString()).doesNotContain("pw,");
    }

    @Test
    void a_named_data_source_takes_what_it_does_not_set_from_the_default() {
        SettingService settings = registry(Map.of("datasource.url", "jdbc:postgresql://db/app", "datasource.username", "app",
                "datasource.traces.url", "jdbc:postgresql://db/traces")).get(SettingService.class);

        assertThat(settings.get(DataSourceSetting.class, "traces"))
                .isEqualTo(new DataSourceSetting("jdbc:postgresql://db/traces", "app", null, 10));
    }

    @Test
    void provides_the_service_and_offers_no_default_data_source_without_a_url() {
        PluginRegistry registry = registry(Map.of());
        registry.install(new HikariDataSourcePlugin());

        assertThat(registry.find(DataSource.class)).isEmpty();
        assertThatThrownBy(() -> registry.get(DataSourceService.class).get("traces"))
                .hasMessageContaining("datasource.traces.url");
        registry.close();
    }

    @Test
    void offers_no_default_data_source_outside_postgres_persistence_even_with_a_url() {
        PluginRegistry registry = registry(Map.of("persistence", "file", "postgres.url", "jdbc:postgresql://db/app"));
        registry.install(new HikariDataSourcePlugin());

        assertThat(registry.provides(DataSource.class)).isFalse();
        registry.close();
    }

    @Test
    void a_service_of_the_host_wins() {
        DataSource own = new com.zaxxer.hikari.HikariDataSource();
        PluginRegistry registry = registry(Map.of("datasource.url", "jdbc:postgresql://db/app", "persistence.kind", "postgres"));
        registry.provide(DataSourceService.class, () -> name -> own);
        registry.install(new HikariDataSourcePlugin());

        assertThat(registry.get(DataSourceService.class).get()).isSameAs(own);
        assertThat(registry.provides(DataSource.class)).isTrue();
        registry.close();
    }
}

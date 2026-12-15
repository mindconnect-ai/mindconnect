package ai.mindconnect.jdbc.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.ServiceLoader;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;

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
                .isEqualTo(DataSourceSetting.of("jdbc:postgresql://db/app", "app", "pw").withPoolSize(4));
        assertThat(settings.get(DataSourceSetting.class).toString()).doesNotContain("pw,");
    }

    @Test
    void a_named_data_source_takes_what_it_does_not_set_from_the_default() {
        SettingService settings = registry(Map.of("datasource.url", "jdbc:postgresql://db/app", "datasource.username", "app",
                "datasource.traces.url", "jdbc:postgresql://db/traces")).get(SettingService.class);

        assertThat(settings.get(DataSourceSetting.class, "traces"))
                .isEqualTo(DataSourceSetting.of("jdbc:postgresql://db/traces").withUsername("app").withPoolSize(10));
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
    void in_postgres_a_data_source_of_the_host_is_the_default_without_a_url() {
        DataSource own = new com.zaxxer.hikari.HikariDataSource();
        PluginRegistry registry = registry(Map.of("persistence.kind", "postgres"));
        registry.provide(DataSource.class, () -> own);
        registry.install(new HikariDataSourcePlugin());

        assertThat(registry.get(DataSource.class)).isSameAs(own);
        assertThat(registry.get(DataSourceService.class).get()).isSameAs(own);
        assertThat(registry.get(DataSourceService.class).get(DataSourceService.DEFAULT)).isSameAs(own);
        assertThat(registry.provides(Sql.class)).isTrue();
        assertThatThrownBy(() -> registry.get(DataSourceService.class).get("traces"))
                .hasMessageContaining("datasource.traces.url");
        registry.close();
    }

    @Test
    void in_postgres_a_data_source_a_later_plugin_provides_is_the_default_without_a_url() {
        DataSource own = new com.zaxxer.hikari.HikariDataSource();
        PluginRegistry registry = registry(Map.of("persistence.kind", "postgres"));
        registry.install(new HikariDataSourcePlugin());
        registry.install(Plugin.of("host-data-source", into -> into.provide(DataSource.class, () -> own)));

        assertThat(registry.get(DataSource.class)).isSameAs(own);
        assertThat(registry.get(DataSourceService.class).get()).isSameAs(own);
        assertThat(registry.provides(Sql.class)).isTrue();
        registry.close();
    }

    @Test
    void in_postgres_without_a_url_nor_a_data_source_the_default_names_the_missing_url() {
        PluginRegistry registry = registry(Map.of("persistence.kind", "postgres"));
        registry.install(new HikariDataSourcePlugin());

        assertThat(registry.find(DataSource.class)).isEmpty();
        assertThatThrownBy(() -> registry.get(DataSourceService.class).get()).hasMessageContaining("datasource.url");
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

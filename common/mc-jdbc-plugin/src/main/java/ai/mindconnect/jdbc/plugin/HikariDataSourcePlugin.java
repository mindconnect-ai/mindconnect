package ai.mindconnect.jdbc.plugin;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The installation's data sources as HikariCP pools, found through {@code ServiceLoader}: provides the
 * {@link DataSourceService} unless the host provides its own, and — where {@code persistence.kind} is
 * {@code postgres} and a default url is set — the default {@link DataSource} and {@link Sql} as defaults,
 * for the plugins that ask for those. Only then: some plugins take a {@link Sql} in the registry as the
 * sign that the installation is in Postgres. Where the host provides the default {@link DataSource} before
 * this plugin is installed, in Postgres the service's default and the {@link Sql} are the host's data
 * source, and no url is needed. Each pool is made on first use and closed with the plugin.
 */
public final class HikariDataSourcePlugin implements Plugin {

    private HikariDataSourceService dataSourceService;

    @Override
    public String name() {
        return "datasource-hikari";
    }

    @Override
    public void install(PluginRegistry registry) {
        SettingService settingService = registry.get(SettingService.class);
        dataSourceService = new HikariDataSourceService(settingService);
        boolean postgres = settingService.get(PersistenceSetting.class).kind() == Persistence.POSTGRES;
        // Read in Postgres whoever's data source is the default, so the installation lists the settings it reads.
        boolean configured = postgres && dataSourceService.isConfigured(DataSourceService.DEFAULT);
        if (postgres && registry.provides(DataSource.class)) {
            // The host's data source is the default; a named one is still a pool of this plugin's.
            registry.provideDefault(DataSourceService.class, () -> name -> DataSourceService.isDefault(name)
                    ? registry.get(DataSource.class) : dataSourceService.get(name));
            registry.provideDefault(Sql.class, () -> Sql.of(registry.get(DataSource.class),
                    new Json(registry.get(ObjectMapper.class))));
            return;
        }
        registry.provideDefault(DataSourceService.class, () -> dataSourceService);
        if (configured) {
            registry.provideDefault(DataSource.class, dataSourceService::get);
            registry.provideDefault(Sql.class, () -> dataSourceService.sql(DataSourceService.DEFAULT,
                    registry.get(ObjectMapper.class)));
        }
    }

    @Override
    public void close() {
        if (dataSourceService != null) {
            dataSourceService.close();
        }
    }
}

package ai.mindconnect.jdbc.plugin;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The installation's data sources as HikariCP pools, found through {@code ServiceLoader}: provides the
 * {@link DataSourceService} unless the host provides its own, and — where {@code persistence.kind} is
 * {@code postgres} and a default url is set — the default {@link DataSource} as a default; in Postgres a
 * {@link Sql} too, which some plugins take as the sign that the installation is in Postgres. Where a plugin of the host provides the default {@link DataSource},
 * in whatever order, in Postgres the service's default and the {@link Sql} are the host's data source, and
 * no url is needed. Each pool is made on first use and closed with the plugin.
 */
public final class HikariDataSourcePlugin implements Plugin {

    private HikariDataSourceService dataSourceService;

    @Override
    public String name() {
        return "datasource-hikari";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        SettingService settingService = registry.get(SettingService.class);
        dataSourceService = new HikariDataSourceService(settingService);
        if (settingService.get(PersistenceSetting.class).kind() != Persistence.POSTGRES) {
            registry.provideDefault(DataSourceService.class, () -> dataSourceService);
            return;
        }
        // Read in Postgres whoever's data source is the default, so the installation lists the settings it reads.
        if (dataSourceService.isConfigured(DataSourceService.DEFAULT)) {
            registry.provideDefault(DataSource.class, dataSourceService::get);
        }
        // Asked on first use, once every plugin is installed: a data source a plugin of the host provides, before
        // or after this one, is the default; else the pool of the default url. A named one is a pool of this plugin's.
        registry.provideDefault(DataSourceService.class, () -> name -> DataSourceService.isDefault(name)
                ? registry.find(DataSource.class).orElseGet(() -> dataSourceService.get(name)) : dataSourceService.get(name));
        registry.provideDefault(Sql.class, () -> Sql.of(registry.find(DataSource.class)
                .orElseGet(() -> dataSourceService.get(DataSourceService.DEFAULT)), new Json(registry.get(ObjectMapper.class))));
    }

    private void close() {
        if (dataSourceService != null) {
            dataSourceService.close();
        }
    }
}

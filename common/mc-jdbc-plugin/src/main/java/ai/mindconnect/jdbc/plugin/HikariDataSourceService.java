package ai.mindconnect.jdbc.plugin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import ai.mindconnect.plugin.setting.SettingService;

/**
 * A HikariCP pool per name, made when the name is first asked for from its {@link DataSourceSetting},
 * and closed with the service.
 */
public final class HikariDataSourceService implements DataSourceService, AutoCloseable {

    private final SettingService settingService;
    private final Map<String, HikariDataSource> pools = new ConcurrentHashMap<>();

    public HikariDataSourceService(SettingService settingService) {
        this.settingService = settingService;
    }

    @Override
    public DataSource get(String name) {
        String key = DataSourceService.isDefault(name) ? DEFAULT : name;
        return pools.computeIfAbsent(key, this::pool);
    }

    /** Whether a url is set for {@code name}, so that asking for it can make a pool. */
    public boolean isConfigured(String name) {
        return setting(name).url() != null;
    }

    @Override
    public void close() {
        pools.values().forEach(HikariDataSource::close);
        pools.clear();
    }

    private HikariDataSource pool(String name) {
        DataSourceSetting setting = setting(name);
        if (setting.url() == null) {
            throw new IllegalStateException("No url for the data source " + name + ": set "
                    + (DEFAULT.equals(name) ? "datasource.url" : "datasource." + name + ".url"));
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("mindconnect-" + name);
        config.setJdbcUrl(setting.url());
        if (setting.username() != null && !setting.username().isBlank()) {
            config.setUsername(setting.username());
        }
        if (setting.password() != null && !setting.password().value().isBlank()) {
            config.setPassword(setting.password().value());
        }
        config.setMaximumPoolSize(setting.poolSize());
        return new HikariDataSource(config);
    }

    private DataSourceSetting setting(String name) {
        return DEFAULT.equals(name) ? settingService.get(DataSourceSetting.class)
                : settingService.get(DataSourceSetting.class, name);
    }
}

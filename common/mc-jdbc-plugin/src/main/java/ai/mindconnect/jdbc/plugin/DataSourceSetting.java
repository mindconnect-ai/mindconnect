package ai.mindconnect.jdbc.plugin;

import ai.mindconnect.plugin.setting.DefaultValue;
import ai.mindconnect.plugin.setting.Formerly;
import ai.mindconnect.plugin.setting.Secret;
import ai.mindconnect.plugin.setting.SettingPrefix;

/**
 * How to reach one data source: {@code datasource.url} for the default, {@code datasource.traces.url}
 * for the one named {@code traces}, which takes what it does not set from the default. The default
 * is also read under the former keys {@code postgres.url}, {@code postgres.username},
 * {@code postgres.password} and {@code postgres.pool-size}.
 *
 * @param url      the JDBC url; without one the data source cannot be made
 * @param poolSize the most connections the pool holds; {@code null} in code leaves it as set elsewhere
 */
@SettingPrefix("datasource")
public record DataSourceSetting(@Formerly("postgres.url") String url, @Formerly("postgres.username") String username,
                                @Formerly("postgres.password") Secret password,
                                @Formerly("postgres.pool-size") @DefaultValue("10") Integer poolSize) {

    /** A data source at {@code url} with a user and a password, pooled as the default says. */
    public static DataSourceSetting of(String url, String username, String password) {
        return of(url).withUsername(username).withPassword(password);
    }

    /**
     * A data source at {@code url}; as a named one it takes its user, password and pool size from the
     * default.
     */
    public static DataSourceSetting of(String url) {
        return new DataSourceSetting(url, null, null, null);
    }

    /** This data source, with {@code username}; {@code null} takes it from the default. */
    public DataSourceSetting withUsername(String username) {
        return new DataSourceSetting(url, username, password, poolSize);
    }

    /** This data source, with {@code password}; {@code null} takes it from the default. */
    public DataSourceSetting withPassword(String password) {
        return new DataSourceSetting(url, username, password == null ? null : Secret.of(password), poolSize);
    }

    /** This data source, holding at most {@code poolSize} connections. */
    public DataSourceSetting withPoolSize(int poolSize) {
        return new DataSourceSetting(url, username, password, poolSize);
    }
}

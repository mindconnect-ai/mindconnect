package ai.mindconnect.jdbc.plugin;

import ai.mindconnect.plugin.DefaultValue;
import ai.mindconnect.plugin.Formerly;
import ai.mindconnect.plugin.Secret;
import ai.mindconnect.plugin.SettingPrefix;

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
        return new DataSourceSetting(url, username, password == null ? null : new Secret(password), null);
    }
}

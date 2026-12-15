package ai.mindconnect.user.adapter.pg;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.user.plugin.UserRepositoryFactory;

/**
 * The users in Postgres, on the data source their {@link PersistenceSetting} names; each store creates its
 * table when it is first asked for.
 */
public final class PgUserPlugin implements Plugin {

    /** The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres}. */
    private static final String STORE = "users";

    @Override
    public String name() {
        return "users-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        registry.provide(UserRepositoryFactory.class, () -> stores(registry.get(DataSourceService.class)
                .sql(persistence.datasource(), registry.get(ObjectMapper.class))));
    }

    private static UserRepositoryFactory stores(Sql sql) {
        return new UserRepositoryFactory() {
            @Override public UserRepository users() { return new PgUserRepository(sql).initSchema(); }
            @Override public ApiTokenRepository apiTokens() { return new PgApiTokenRepository(sql).initSchema(); }
            @Override public UserToolRepository userTools() { return new PgUserToolRepository(sql).initSchema(); }
            @Override public NotificationRepository notifications() {
                return new PgNotificationRepository(sql).initSchema();
            }
            @Override public PreferenceRepository preferences() { return new PgPreferenceRepository(sql).initSchema(); }
        };
    }
}

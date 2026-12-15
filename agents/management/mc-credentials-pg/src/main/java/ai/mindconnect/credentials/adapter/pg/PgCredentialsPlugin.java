package ai.mindconnect.credentials.adapter.pg;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.credentials.plugin.CredentialsRepositoryFactory;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The credentials in Postgres, on the data source their {@link PersistenceSetting} names; each store
 * creates its table when it is first asked for. The {@link CredentialsPlugin} serves them.
 */
public final class PgCredentialsPlugin implements Plugin {

    /** The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres}. */
    private static final String STORE = "credentials";

    @Override
    public String name() {
        return "credentials-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        registry.provide(CredentialsRepositoryFactory.class, () -> {
            Sql sql = registry.get(DataSourceService.class).sql(persistence.datasource(), registry.get(ObjectMapper.class));
            return new CredentialsRepositoryFactory() {
                @Override public ConnectionRepository connections() { return new PgConnectionRepository(sql).initSchema(); }
                @Override public OAuthProviderRepository oAuthProviders() {
                    return new PgOAuthProviderRepository(sql).initSchema();
                }
            };
        });
    }
}

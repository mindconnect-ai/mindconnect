package ai.mindconnect.credentials.adapter.pg;

import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.credentials.plugin.CredentialsRepositoryFactory;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The credentials in Postgres, on the registry's {@link Sql}; each store creates its table when it is
 * first asked for. The {@link CredentialsPlugin} serves them.
 */
public final class PgCredentialsPlugin implements Plugin {

    @Override
    public String name() {
        return "credentials-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(CredentialsRepositoryFactory.class, () -> {
            Sql sql = registry.get(Sql.class);
            return new CredentialsRepositoryFactory() {
                @Override public ConnectionRepository connections() { return new PgConnectionRepository(sql).initSchema(); }
                @Override public OAuthProviderRepository oAuthProviders() {
                    return new PgOAuthProviderRepository(sql).initSchema();
                }
            };
        });
    }
}

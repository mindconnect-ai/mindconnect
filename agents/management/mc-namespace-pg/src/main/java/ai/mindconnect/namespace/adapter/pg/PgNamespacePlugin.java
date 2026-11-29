package ai.mindconnect.namespace.adapter.pg;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespaceRepositoryFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The namespaces in Postgres, one row each in {@code mc_namespace}, on the runtime's {@link Sql};
 * the {@link NamespacePlugin} serves them.
 */
public final class PgNamespacePlugin implements Plugin {

    @Override
    public String name() {
        return "namespaces-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(NamespaceRepositoryFactory.class,
                () -> () -> new PgNamespaceRepository(registry.get(Sql.class)).initSchema());
    }
}

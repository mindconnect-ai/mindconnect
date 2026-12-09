package ai.mindconnect.namespace.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespaceRepositoryFactory;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The namespaces in Postgres, one row each in {@code mc_namespace}, on the runtime's {@link Sql};
 * the {@link NamespacePlugin} serves them. Deleting a namespace removes its rows from every namespaced
 * table and drops its pgvector tables.
 */
public final class PgNamespacePlugin implements Plugin {

    @Override
    public String name() {
        return "namespaces-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(NamespaceRepositoryFactory.class, () -> new NamespaceRepositoryFactory() {
            @Override
            public NamespaceRepository namespaces() {
                return new PgNamespaceRepository(registry.get(Sql.class)).initSchema();
            }

            @Override
            public void purge(Namespace namespace) {
                new PgNamespacePurge(registry.get(Sql.class)).purge(namespace);
            }
        });
    }
}

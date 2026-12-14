package ai.mindconnect.namespace.adapter.pg;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespaceRepositoryFactory;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The namespaces in Postgres, one row each in {@code mc_namespace}, on the data source their
 * {@link PersistenceSetting} names;
 * the {@link NamespacePlugin} serves them. Deleting a namespace removes its rows from every namespaced
 * table and drops its pgvector tables.
 */
public final class PgNamespacePlugin implements Plugin {

    /** The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres}. */
    private static final String STORE = "namespaces";

    @Override
    public String name() {
        return "namespaces-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        registry.provide(NamespaceRepositoryFactory.class, () -> new NamespaceRepositoryFactory() {
            @Override
            public NamespaceRepository namespaces() {
                return new PgNamespaceRepository(sql(registry, persistence)).initSchema();
            }

            @Override
            public void purge(Namespace namespace) {
                new PgNamespacePurge(sql(registry, persistence)).purge(namespace);
            }
        });
    }

    private static Sql sql(PluginRegistry registry, PersistenceSetting persistence) {
        return registry.get(DataSourceService.class).sql(persistence.datasource(), registry.get(ObjectMapper.class));
    }
}

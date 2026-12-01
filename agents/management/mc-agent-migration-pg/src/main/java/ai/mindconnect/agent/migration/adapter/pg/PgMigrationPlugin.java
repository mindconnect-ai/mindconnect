package ai.mindconnect.agent.migration.adapter.pg;

import ai.mindconnect.agent.migration.MigrationLog;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeData;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The migration log, the earlier runtime's data, the stored namespaces, sessions, agents and workflows of an installation in Postgres, on the runtime's {@link Sql}. */
public final class PgMigrationPlugin implements Plugin {

    @Override
    public String name() {
        return "migrations-postgres";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(MigrationLog.class, () -> new PgMigrationLog(registry.get(Sql.class),
                registry.get(ScopeSupplier.class)).initSchema());
        registry.provide(EarlierRuntimeData.class, () -> new PgEarlierRuntimeData(registry.get(Sql.class),
                registry.get(ScopeSupplier.class)));
        registry.provide(NamespaceDocuments.class, () -> new PgNamespaceDocuments(registry.get(Sql.class)));
        registry.provide(StoredDocuments.class, () -> new PgStoredDocuments(registry.get(Sql.class),
                registry.get(ScopeSupplier.class)));
    }
}

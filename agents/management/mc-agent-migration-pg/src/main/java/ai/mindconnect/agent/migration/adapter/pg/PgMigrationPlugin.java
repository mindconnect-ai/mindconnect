package ai.mindconnect.agent.migration.adapter.pg;

import ai.mindconnect.agent.migration.MigrationLog;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeData;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** The migration log, the earlier runtime's data, the stored namespaces, sessions, agents and workflows of an installation in Postgres, on the runtime's {@link Sql}. */
public final class PgMigrationPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "migrations";

    @Override
    public String name() {
        return "migrations-postgres";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(MigrationLog.class, () -> new PgMigrationLog(sql.get(),
                registry.get(ScopeSupplier.class)).initSchema());
        registry.provide(EarlierRuntimeData.class, () -> new PgEarlierRuntimeData(sql.get(),
                registry.get(ScopeSupplier.class)));
        registry.provide(NamespaceDocuments.class, () -> new PgNamespaceDocuments(sql.get()));
        registry.provide(StoredDocuments.class, () -> new PgStoredDocuments(sql.get(),
                registry.get(ScopeSupplier.class)));
    }
}

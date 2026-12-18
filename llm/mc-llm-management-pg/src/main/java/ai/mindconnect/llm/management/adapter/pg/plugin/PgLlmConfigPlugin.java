package ai.mindconnect.llm.management.adapter.pg.plugin;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.llm.management.adapter.pg.PgLlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The LLM configurations and prices in Postgres, a namespace column per table from the registry's
 * {@link TenantScope} — where the {@link PersistenceSetting} of {@value #STORE} says {@code postgres},
 * on the data source it names.
 */
public final class PgLlmConfigPlugin implements Plugin {

    /** The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres}. */
    private static final String STORE = "llm-configs";

    @Override
    public String name() {
        return STORE + "-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        registry.provide(LlmRepositoryFactory.class, () -> {
            Sql sql = registry.get(DataSourceService.class).sql(persistence.datasource(), registry.get(ObjectMapper.class));
            return new PgLlmRepositoryFactory(sql, registry.find(TenantScope.class).orElseGet(TenantScope::local));
        });
    }
}

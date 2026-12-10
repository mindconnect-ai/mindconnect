package ai.mindconnect.llm.adapter.pg;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The LLM configurations and prices in the Postgres database the registry's {@link Sql} works on, a
 * namespace column per table, from the registry's {@link LlmScopeSupplier}.
 */
public final class PgLlmRepositoryPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "llm-configs";

    @Override
    public String name() {
        return "llm-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(LlmRepositoryFactory.class,
                () -> new PgLlmRepositoryFactory(sql.get(), registry.get(LlmScopeSupplier.class)));
    }
}

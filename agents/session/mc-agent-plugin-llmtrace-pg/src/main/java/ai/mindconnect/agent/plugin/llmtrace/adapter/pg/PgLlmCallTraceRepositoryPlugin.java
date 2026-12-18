package ai.mindconnect.agent.plugin.llmtrace.adapter.pg;

import java.util.List;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.plugin.llmtrace.LlmCallTracePlugin;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** The traces of the LLM calls in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgLlmCallTraceRepositoryPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "llm-traces";

    @Override
    public String name() {
        return "trace-repository-pg";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(LlmCallTracePlugin.MAX_PER_SESSION);
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(LlmCallTraceRepository.class, () -> new PgLlmCallTraceRepository(sql.get(),
                registry.getSetting(LlmCallTracePlugin.MAX_PER_SESSION), registry.get(ScopeSupplier.class)).initSchema());
    }
}

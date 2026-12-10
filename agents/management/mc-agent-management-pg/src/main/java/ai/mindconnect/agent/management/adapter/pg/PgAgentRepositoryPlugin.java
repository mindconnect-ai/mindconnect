package ai.mindconnect.agent.management.adapter.pg;

import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** Agents in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgAgentRepositoryPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "agents";

    @Override
    public String name() {
        return "agent-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(AgentRepository.class,
                () -> new PgAgentRepository(sql.get(), registry.get(ScopeSupplier.class),
                        AccessFilterSupplier.installed(() -> registry.find(AccessFilterSupplier.class))).initSchema());
    }
}

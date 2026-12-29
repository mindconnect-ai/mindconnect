package ai.mindconnect.mcp.export.adapter.pg;

import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** The MCP exports in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgMcpExportStorePlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "mcp-exports";

    @Override
    public String name() {
        return "mcp-export-store-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(McpExportRepository.class, () -> new PgMcpExportRepository(sql.get(),
                registry.get(ScopeSupplier.class), registry.get(ObjectMapper.class)).initSchema());
    }
}

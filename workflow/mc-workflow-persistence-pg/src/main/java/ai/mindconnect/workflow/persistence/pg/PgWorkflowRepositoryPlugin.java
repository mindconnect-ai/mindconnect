package ai.mindconnect.workflow.persistence.pg;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;
import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The workflows and their instances in the Postgres database the registry's {@link Sql} works on, a
 * partition column per table; workflows kept on files under the data directory before are taken over.
 * The {@link WorkflowRepositoryPlugin} serves them.
 */
public final class PgWorkflowRepositoryPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "workflows";

    @Override
    public String name() {
        return "workflow-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(WorkflowRepositoryFactory.class, () -> new PgWorkflowRepositoryFactory(sql.get(),
                registry.get(WorkflowPartition.class)::partition, registry.getSetting(SharedSetting.DATA_DIRECTORY),
                registry.get(JsonMapperFactory.class)));
    }
}

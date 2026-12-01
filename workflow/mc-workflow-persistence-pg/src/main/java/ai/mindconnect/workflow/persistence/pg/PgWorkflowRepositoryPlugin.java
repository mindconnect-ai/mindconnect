package ai.mindconnect.workflow.persistence.pg;

import ai.mindconnect.plugin.SharedSetting;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/**
 * The workflows and their instances in the Postgres database the registry's {@link Sql} works on, a
 * partition column per table; workflows kept on files under the data directory before are taken over.
 * The {@link WorkflowRepositoryPlugin} serves them.
 */
public final class PgWorkflowRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "workflow-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(WorkflowRepositoryFactory.class, () -> new PgWorkflowRepositoryFactory(registry.get(Sql.class),
                registry.get(WorkflowPartition.class)::partition, registry.setting(SharedSetting.DATA_DIRECTORY),
                registry.get(JsonMapperFactory.class)));
    }
}

package ai.mindconnect.workflow.persistence.pg;

import java.nio.file.Path;
import java.util.function.Supplier;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/** The workflows and their instances in the Postgres database the registry's {@link Sql} works on. */
public final class PgWorkflowRepositoryPlugin extends WorkflowRepositoryPlugin {

    private final Path importFrom;
    private final Supplier<String> partition;

    /**
     * @param importFrom where workflows kept on files before are taken over from
     * @param partition  the partition of the call, such as its namespace
     */
    public PgWorkflowRepositoryPlugin(Path importFrom, Supplier<String> partition) {
        this.importFrom = importFrom;
        this.partition = partition;
    }

    @Override
    protected WorkflowRepositoryFactory factory(PluginRegistry registry) {
        return new PgWorkflowRepositoryFactory(registry.get(Sql.class), partition, importFrom,
                registry.get(JsonMapperFactory.class));
    }
}

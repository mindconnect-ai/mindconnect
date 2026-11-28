package ai.mindconnect.workflow.persistence.file;

import java.nio.file.Path;
import java.util.function.Supplier;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/** The workflows and their instances on files under the data directory, a folder per partition. */
public final class FileWorkflowRepositoryPlugin extends WorkflowRepositoryPlugin {

    private final Path dataDir;
    private final Supplier<String> partition;

    /** @param partition the partition of the call, such as its namespace */
    public FileWorkflowRepositoryPlugin(Path dataDir, Supplier<String> partition) {
        this.dataDir = dataDir;
        this.partition = partition;
    }

    @Override
    protected WorkflowRepositoryFactory factory(PluginRegistry registry) {
        return new FileWorkflowRepositoryFactory(dataDir, partition, registry.get(JsonMapperFactory.class));
    }
}

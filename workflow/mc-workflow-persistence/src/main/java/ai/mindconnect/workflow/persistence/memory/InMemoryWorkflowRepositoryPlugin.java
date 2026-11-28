package ai.mindconnect.workflow.persistence.memory;

import java.nio.file.Path;
import java.util.function.Supplier;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/** The workflows kept in memory, gone with the process; an instance's own files still go to a directory. */
public final class InMemoryWorkflowRepositoryPlugin extends WorkflowRepositoryPlugin {

    private final Path instancesDir;
    private final Supplier<String> partition;

    /** @param partition the partition of the call, such as its namespace */
    public InMemoryWorkflowRepositoryPlugin(Path instancesDir, Supplier<String> partition) {
        this.instancesDir = instancesDir;
        this.partition = partition;
    }

    @Override
    protected WorkflowRepositoryFactory factory(PluginRegistry registry) {
        return new InMemoryWorkflowRepositoryFactory(instancesDir, partition, registry.get(JsonMapperFactory.class));
    }
}

package ai.mindconnect.workflow.persistence;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/**
 * The workflows and their instances as a plugin of the kernel, from the {@link WorkflowRepositoryFactory}
 * a store plugin provides — on files, in a database — and kept in memory where none does, in the one
 * partition {@code local} unless a {@link WorkflowPartition} says otherwise.
 */
public final class WorkflowRepositoryPlugin implements Plugin {

    /**
     * The installation's data directory: the key every store on files of an installation reads. Kept in
     * memory, an instance's own files still go below it.
     */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "workflow-repository";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(WorkflowPartition.class, () -> WorkflowPartition.fixed("local"));
        registry.provideDefault(WorkflowRepositoryFactory.class, () -> new InMemoryWorkflowRepositoryFactory(
                registry.setting(DATA_DIRECTORY), registry.get(WorkflowPartition.class)::partition,
                registry.get(JsonMapperFactory.class)));
        registry.provide(WorkflowDataRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowDataRepository());
        registry.provide(WorkflowInstanceRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowInstanceRepository());
    }
}

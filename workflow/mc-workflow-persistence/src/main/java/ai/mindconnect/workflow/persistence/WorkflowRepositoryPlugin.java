package ai.mindconnect.workflow.persistence;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.run.WorkflowRunService;
import ai.mindconnect.workflow.run.WorkflowRunner;

/**
 * The workflows and their instances as a plugin of the kernel, from the {@link WorkflowRepositoryFactory}
 * a store plugin provides — on files, in a database — and kept in memory where none does, in the one
 * partition {@code local} unless a {@link WorkflowPartition} says otherwise; and the {@link WorkflowRunner} that
 * runs them and keeps its runs there, resolving {@code ${env.X}} through the runtime's {@link EnvVarResolver}.
 */
public final class WorkflowRepositoryPlugin implements Plugin {

    /**
     * The installation's data directory: the key every store on files of an installation reads. Kept in
     * memory, an instance's own files still go below it.
     */

    @Override
    public String name() {
        return "workflow-repository";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(WorkflowPartition.class, () -> WorkflowPartition.fixed("local"));
        registry.provideDefault(WorkflowRepositoryFactory.class, () -> new InMemoryWorkflowRepositoryFactory(
                registry.getSetting(SharedSetting.DATA_DIRECTORY), registry.get(WorkflowPartition.class)::partition,
                registry.get(JsonMapperFactory.class)));
        registry.provide(WorkflowDataRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowDataRepository());
        registry.provide(WorkflowInstanceRepository.class,
                () -> registry.get(WorkflowRepositoryFactory.class).workflowInstanceRepository());
        // On the registry's run store, so a check the access plugin lays over it holds for the runner's runs.
        registry.provide(WorkflowRunner.class, () -> new WorkflowRunService(registry.get(WorkflowInstanceRepository.class),
                () -> registry.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system).shared().asMap(),
                registry.get(JsonMapperFactory.class)));
    }
}

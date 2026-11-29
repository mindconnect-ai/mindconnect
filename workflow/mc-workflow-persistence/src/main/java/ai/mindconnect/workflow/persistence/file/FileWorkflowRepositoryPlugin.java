package ai.mindconnect.workflow.persistence.file;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/**
 * The workflows and their instances on files under the data directory, a folder per partition of the
 * registry's {@link WorkflowPartition}; the {@link WorkflowRepositoryPlugin} serves them.
 */
public final class FileWorkflowRepositoryPlugin implements Plugin {

    /**
     * The installation's data directory: the key every store on files of an installation reads, declared
     * here as well, so the store on files does not depend on the plugin that serves it.
     */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "workflow-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(WorkflowRepositoryFactory.class, () -> new FileWorkflowRepositoryFactory(
                registry.setting(DATA_DIRECTORY),
                registry.get(WorkflowPartition.class)::partition, registry.get(JsonMapperFactory.class)));
    }
}

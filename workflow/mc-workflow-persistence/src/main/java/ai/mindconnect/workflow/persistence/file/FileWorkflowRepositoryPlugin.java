package ai.mindconnect.workflow.persistence.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.workflow.persistence.WorkflowRepositoryPlugin;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;
import ai.mindconnect.workflow.persistence.port.WorkflowRepositoryFactory;

/**
 * The workflows and their instances on files under the data directory, a folder per partition of the
 * registry's {@link WorkflowPartition}; the {@link WorkflowRepositoryPlugin} serves them.
 */
public final class FileWorkflowRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "workflows";

    /**
     * The installation's data directory: the key every store on files of an installation reads, declared
     * here as well, so the store on files does not depend on the plugin that serves it.
     */

    @Override
    public String name() {
        return "workflow-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(WorkflowRepositoryFactory.class, () -> new FileWorkflowRepositoryFactory(
                registry.getSetting(SharedSetting.DATA_DIRECTORY),
                registry.get(WorkflowPartition.class)::partition, registry.get(JsonMapperFactory.class)));
    }
}

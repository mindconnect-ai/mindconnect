package ai.mindconnect.agent.registry.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.Setting;

/**
 * The registry sources on files under the data directory, in the folder of the namespace each call
 * works in, as the store in Postgres keeps them: a namespace's admin sees and edits its own, and a
 * source names a token variable of the process, so one namespace must not edit another's.
 */
public final class FileRegistrySourcePlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    static final String STORE = "registries";

    @Override
    public String name() {
        return "registry-sources-file";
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
        registry.provide(RegistrySourceRepository.class, () -> new FileRegistrySourceRepository(
                registry.getSetting(SharedSetting.DATA_DIRECTORY), registry.get(ScopeSupplier.class), registry.get(JsonMapperFactory.class)));
    }
}

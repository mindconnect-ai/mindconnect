package ai.mindconnect.llm.management.adapter.file.plugin;

import ai.mindconnect.llm.management.adapter.file.FileLlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * The LLM configurations and prices on files under the data directory, a folder per namespace of the
 * registry's {@link TenantScope}, written with the registry's mapper — where the
 * {@link PersistenceSetting} of {@value #STORE} says {@code file}.
 */
public final class FileLlmConfigPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "llm-configs";

    @Override
    public String name() {
        return STORE + "-file";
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
        registry.provide(LlmRepositoryFactory.class, () -> new FileLlmRepositoryFactory(
                registry.getSetting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.find(TenantScope.class).orElseGet(TenantScope::local)));
    }
}

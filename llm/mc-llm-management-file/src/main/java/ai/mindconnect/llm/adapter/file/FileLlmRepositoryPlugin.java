package ai.mindconnect.llm.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The LLM configurations and prices on files under the data directory, a folder per namespace of the
 * registry's {@link LlmScopeSupplier}, written with the registry's mapper.
 */
public final class FileLlmRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "llm-configs";


    @Override
    public String name() {
        return "llm-repository-file";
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
                registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class), registry.get(LlmScopeSupplier.class)));
    }
}

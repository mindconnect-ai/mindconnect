package ai.mindconnect.llm.adapter.file;

import ai.mindconnect.plugin.SharedSetting;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.port.out.LlmRepositoryFactory;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The LLM configurations and prices on files under the data directory, a folder per namespace of the
 * registry's {@link LlmScopeSupplier}, written with the registry's mapper.
 */
public final class FileLlmRepositoryPlugin implements Plugin {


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
        registry.provide(LlmRepositoryFactory.class, () -> new FileLlmRepositoryFactory(
                registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class), registry.get(LlmScopeSupplier.class)));
    }
}

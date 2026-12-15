package ai.mindconnect.agent.tool.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The operator's tool settings, one file per namespace under the data directory. */
public final class FileToolRepositoryPlugin implements Plugin {


    @Override
    public String name() {
        return "tool-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(ToolRepository.class, () -> new FileToolRepository(registry.getSetting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}

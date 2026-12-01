package ai.mindconnect.namespace.adapter.file;

import ai.mindconnect.plugin.SharedSetting;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespaceRepositoryFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The namespaces on files, under {@code <dataDir>/system/namespaces}, written by the runtime's mapper;
 * the {@link NamespacePlugin} serves them.
 */
public final class FileNamespacePlugin implements Plugin {

    @Override
    public String name() {
        return "namespaces-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(NamespaceRepositoryFactory.class, () -> () -> new FileNamespaceRepository(
                registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class)));
    }
}

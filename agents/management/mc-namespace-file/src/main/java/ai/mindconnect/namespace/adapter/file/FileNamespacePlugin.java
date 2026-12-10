package ai.mindconnect.namespace.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespaceRepositoryFactory;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * The namespaces on files, under {@code <dataDir>/system/namespaces}, written by the runtime's mapper;
 * the {@link NamespacePlugin} serves them. Deleting a namespace removes {@code <dataDir>/<namespace>}.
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
        registry.provide(NamespaceRepositoryFactory.class, () -> new NamespaceRepositoryFactory() {
            @Override
            public NamespaceRepository namespaces() {
                return new FileNamespaceRepository(registry.setting(SharedSetting.DATA_DIRECTORY),
                        registry.get(ObjectMapper.class));
            }

            @Override
            public void purge(Namespace namespace) {
                new FileNamespacePurge(registry.setting(SharedSetting.DATA_DIRECTORY)).purge(namespace);
            }
        });
    }
}

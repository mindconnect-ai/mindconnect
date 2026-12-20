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
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * The namespaces on files, under {@code <dataDir>/system/namespaces}, written by the runtime's mapper;
 * the {@link NamespacePlugin} serves them. Deleting a namespace removes {@code <dataDir>/<namespace>}.
 */
public final class FileNamespacePlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "namespaces";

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
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(NamespaceRepositoryFactory.class, () -> new NamespaceRepositoryFactory() {
            @Override
            public NamespaceRepository namespaces() {
                return new FileNamespaceRepository(registry.getSetting(SharedSetting.DATA_DIRECTORY),
                        registry.get(ObjectMapper.class));
            }

            @Override
            public void purge(Namespace namespace) {
                new FileNamespacePurge(registry.getSetting(SharedSetting.DATA_DIRECTORY)).purge(namespace);
            }
        });
    }
}

package ai.mindconnect.agent.registry.adapter.file;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The registry sources on files under the data directory, in the folder of the namespace each call
 * works in, as the store in Postgres keeps them: a namespace's admin sees and edits its own, and a
 * source names a token variable of the process, so one namespace must not edit another's.
 */
public final class FileRegistrySourcePlugin implements Plugin {

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    /** The namespace start-up works in. */
    public static final Setting<String> STARTUP_NAMESPACE = Setting.text("namespace",
            "the installation's own namespace, which start-up works in").defaultsTo("local");

    @Override
    public String name() {
        return "registry-sources-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(RegistrySourceRepository.class, () -> new FileRegistrySourceRepository(
                registry.setting(DATA_DIRECTORY), registry.get(ScopeSupplier.class), registry.get(JsonMapperFactory.class)));
    }
}

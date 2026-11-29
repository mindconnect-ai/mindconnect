package ai.mindconnect.agent.plugin.filestore;

import java.nio.file.Path;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import java.util.List;
import ai.mindconnect.plugin.Setting;
import java.util.Map;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.filestore.FileStore;
import ai.mindconnect.filestore.SpiFileStoreFactory;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.tools.VectorStores;

/**
 * The files of an installation: the store uploads go into, the vector
 * stores they are indexed in, and the reader that hands a model the bytes of
 * a file a message refers to.
 */
public final class FilePlugin implements Plugin {

    private static final String FILESYSTEM = "filesystem";

    /** The kind of file store: {@code filesystem}, or a backend registered for the SPI. */
    public static final Setting<String> BACKEND = Setting.text("file-store.backend",
            "the kind of file store: filesystem, or a backend registered for the SPI").defaultsTo(FILESYSTEM);

    @Override
    public String name() {
        return "files";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(BACKEND, InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        // The filesystem store is built here, not found by the SPI: it writes with the runtime's mapper factory.
        registry.provide(FileStore.class, () -> {
            String backend = registry.setting(BACKEND);
            Path dataDirectory = registry.setting(InstallationSetting.DATA_DIRECTORY);
            return FILESYSTEM.equals(backend)
                    ? new FilesystemFileStore(dataDirectory, registry.get(ScopeSupplier.class),
                            registry.get(JsonMapperFactory.class))
                    : new SpiFileStoreFactory(backend,
                            Map.of("baseDir", dataDirectory.toString()), registry.get(ScopeSupplier.class)).fileStore();
        });
        registry.provide(VectorStores.class, () -> VectorStores.fromEnvironment(registry.get(ToolEnvironment.class))
                .orElseThrow(() -> new IllegalStateException(
                        "The vector stores could not be opened from the tool settings, see VectorStores.fromEnvironment")));
        registry.provide(MediaReader.class, () -> new FileStoreMediaReader(registry.get(FileStore.class)));
    }
}

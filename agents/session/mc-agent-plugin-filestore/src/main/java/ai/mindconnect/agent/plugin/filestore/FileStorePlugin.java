package ai.mindconnect.agent.plugin.filestore;

import java.nio.file.Path;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import java.util.List;
import ai.mindconnect.plugin.setting.Setting;
import java.util.Map;

import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.SpiFileStoreFactory;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The files of an installation: the store uploads go into, and the reader
 * that hands a model the bytes of a file a message refers to.
 */
public final class FileStorePlugin implements Plugin {

    @Override
    public String name() {
        return "files";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.FILE_STORE_PERSISTENCE, InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        // The filesystem store is built here, not found by the SPI: it writes with the runtime's mapper factory.
        // A default: a store that keeps the files elsewhere, in Postgres say, chooses itself by its setting.
        registry.provideDefault(FileStore.class, () -> {
            String backend = InstallationSetting.fileStorePersistence(registry);
            Path dataDirectory = registry.getSetting(InstallationSetting.DATA_DIRECTORY);
            return InstallationSetting.FILE.equals(backend)
                    ? new FilesystemFileStore(dataDirectory, registry.get(ScopeSupplier.class),
                            registry.get(JsonMapperFactory.class))
                    : new SpiFileStoreFactory(backend,
                            Map.of("baseDir", dataDirectory.toString()), registry.get(ScopeSupplier.class)).fileStore();
        });
        registry.provide(MediaReader.class, () -> new FileStoreMediaReader(registry.get(FileStore.class)));
    }
}

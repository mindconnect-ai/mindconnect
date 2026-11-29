package ai.mindconnect.agent.session.api.domain;

import java.nio.file.Path;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The settings every plugin of an installation reads alike, so one value moves all of them: the
 * sessions, the uploads and the traces on files go under the same directory, and the uploads go
 * where the rest is kept unless the installation names another place.
 */
public final class InstallationSetting {

    private static final String POSTGRES = "postgres";
    private static final String FILESYSTEM = "filesystem";

    /** Where an installation keeps its files, a folder per namespace below it. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    /** Where an installation keeps what it keeps: {@code file}, {@code postgres} or {@code memory}. */
    public static final Setting<String> PERSISTENCE = Setting.text("persistence",
            "where the installation keeps what it keeps: file, postgres or memory").defaultsTo("file");

    /**
     * The kind of file store the uploads go into: {@code filesystem}, {@code postgres} or a backend
     * registered for the SPI. Read it through {@link #fileStoreBackend}, which knows its default.
     */
    public static final Setting<String> FILE_STORE_BACKEND = Setting.text("file-store.backend",
            "the kind of file store: filesystem, postgres or a backend registered for the SPI; "
                    + "unset, postgres under Postgres persistence and filesystem otherwise").defaultsTo(FILESYSTEM);

    private InstallationSetting() {
    }

    /**
     * The file store backend as set, else the one that goes with the persistence: an installation in
     * Postgres keeps its uploads in the database too, every other one on the filesystem.
     */
    public static String fileStoreBackend(PluginRegistry registry) {
        String withPersistence = POSTGRES.equals(registry.setting(PERSISTENCE)) ? POSTGRES : FILESYSTEM;
        return registry.setting(FILE_STORE_BACKEND.defaultsTo(withPersistence));
    }
}

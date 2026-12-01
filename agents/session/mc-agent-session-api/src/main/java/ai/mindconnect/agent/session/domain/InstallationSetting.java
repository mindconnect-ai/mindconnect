package ai.mindconnect.agent.session.domain;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The settings every plugin of an installation reads alike, so one value moves all of them: the
 * sessions, the uploads and the traces on files go under the same directory, and the uploads go
 * where the rest is kept unless the installation names another place.
 */
public final class InstallationSetting {

    public static final String MEMORY = "memory";
    public static final String FILE = "file";
    public static final String POSTGRES = "postgres";

    /** Where an installation keeps its files, a folder per namespace below it. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    /** Where an installation keeps what it keeps: {@code file}, {@code postgres} or {@code memory}. */
    public static final Setting<String> PERSISTENCE = Setting.text("persistence",
            "where the installation keeps what it keeps: file, postgres or memory").defaultsTo(FILE);

    /**
     * Where the turns' task queue keeps its tasks: {@code memory}, {@code file} under the data directory or
     * {@code postgres}. Unlike the other stores it does not follow {@link #PERSISTENCE}: a queue that keeps
     * its tasks is chosen on purpose, since a waiting turn that outlives the process is what it is for and
     * it is not yet tested as widely as the queue in memory.
     */
    public static final Setting<String> TASK_QUEUE_PERSISTENCE = Setting.of("task-queue.persistence",
            "where the turns' task queue keeps its tasks: memory, file or postgres; memory unless set, "
                    + "whatever persistence says", text -> oneOf(text, Set.of(MEMORY, FILE, POSTGRES), "a task queue"))
            .formerly("task-queue.store").formerValue("jdbc", POSTGRES).defaultsTo(MEMORY);

    /**
     * Where the uploads go: {@code file} under the data directory, {@code postgres} or a backend registered
     * for the file store SPI. Read it through {@link #fileStorePersistence}, which knows its default.
     */
    public static final Setting<String> FILE_STORE_PERSISTENCE = Setting.of("file-store.persistence",
            "where the uploads go: file, postgres or a backend registered for the SPI; unset, postgres under "
                    + "Postgres persistence and file otherwise", InstallationSetting::fileStore)
            .formerly("file-store.backend").formerValue("filesystem", FILE).defaultsTo(FILE);

    private InstallationSetting() {
    }

    /**
     * Where the uploads go as set, else as {@link #PERSISTENCE} says: an installation in Postgres keeps its
     * uploads in the database too, one on files and one in memory on files — no file store keeps files in
     * memory.
     */
    public static String fileStorePersistence(PluginRegistry registry) {
        String withPersistence = POSTGRES.equals(registry.setting(PERSISTENCE)) ? POSTGRES : FILE;
        return registry.setting(FILE_STORE_PERSISTENCE.defaultsTo(withPersistence));
    }

    /** {@code text} in lower case when it is one of {@code values}; else refused, naming those that exist. */
    public static String oneOf(String text, Set<String> values, String what) {
        String value = text.strip().toLowerCase(Locale.ROOT);
        if (!values.contains(value)) {
            throw new IllegalArgumentException("there is no " + what + " for '" + value + "', only for "
                    + String.join(", ", values.stream().sorted().toList()));
        }
        return value;
    }

    private static String fileStore(String text) {
        String value = text.strip();
        if (MEMORY.equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("no file store keeps files in memory: file, postgres or a backend "
                    + "registered for the SPI");
        }
        return value;
    }
}

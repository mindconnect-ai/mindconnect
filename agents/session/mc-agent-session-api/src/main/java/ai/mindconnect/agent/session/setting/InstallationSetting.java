package ai.mindconnect.agent.session.setting;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;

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
    public static final Setting<Path> DATA_DIRECTORY = SharedSetting.DATA_DIRECTORY;

    /**
     * Where the turns' task queue keeps its tasks: {@code memory}, {@code file} under the data directory or
     * {@code postgres}. Unlike the other stores it does not follow {@link PersistenceSetting}: a queue that keeps
     * its tasks is chosen on purpose, since a waiting turn that outlives the process is what it is for. Read it
     * through {@link #taskQueuePersistence}, which knows its default where a program sets none.
     */
    public static final Setting<String> TASK_QUEUE_PERSISTENCE = Setting.of("task-queue.persistence",
            "where the turns' task queue keeps its tasks: memory, file or postgres; memory unless set, "
                    + "whatever persistence says", text -> oneOf(text, Set.of(MEMORY, FILE, POSTGRES), "a task queue"))
            .formerly("task-queue.store").formerValue("jdbc", POSTGRES).defaultsTo(MEMORY);

    /**
     * How long the record of a finished task tree — a turn with its tool calls and sub-agents — stays in the
     * task queue before it is forgotten; zero or negative keeps it forever. Its messages stay with the session:
     * the record only answers "how did this turn end" while somebody may still ask, and a queue that keeps
     * every record grows by every turn and reads them all on every look.
     */
    public static final Setting<Duration> TASK_QUEUE_RETENTION = Setting.duration("task-queue.retention",
            "how long a finished turn's task records stay in the task queue, e.g. 1h; 0 keeps them forever")
            .defaultsTo(Duration.ofHours(1));

    /**
     * How often the task queue renews its leases, takes back expired ones and forgets what is past
     * {@link #TASK_QUEUE_RETENTION}; well under the lease of a queue in Postgres.
     */
    public static final Setting<Duration> TASK_QUEUE_MAINTENANCE_INTERVAL = Setting.duration(
            "task-queue.maintenance-interval",
            "how often the task queue renews leases, reclaims expired ones and forgets old records, e.g. 20s")
            .defaultsTo(Duration.ofSeconds(20));

    /**
     * How long a stopped turn has to end by itself — store what the model had said, say how it ended — before
     * the task queue interrupts its thread; a tool call that registered no way to stop is interrupted at once.
     */
    public static final Setting<Duration> TASK_QUEUE_CANCEL_GRACE = Setting.duration("task-queue.cancel-grace",
            "how long a stopped turn may take to end by itself before its thread is interrupted, e.g. 5s")
            .defaultsTo(Duration.ofSeconds(5));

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
     * Where the turns' task queue keeps its tasks as set, else on files where the installation keeps its stores
     * on files — a turn waiting for an answer outlives the process — and in memory otherwise. A host that wants
     * the queue in memory whatever the persistence, as the Spring starter does, sets {@link #TASK_QUEUE_PERSISTENCE}.
     *
     * @throws IllegalStateException for {@code postgres} without Postgres persistence: the queue in the database
     *         works on the runtime's data source, which only Postgres persistence has
     */
    public static String taskQueuePersistence(PluginRegistry registry) {
        Persistence persistence = registry.get(SettingService.class).get(PersistenceSetting.class).kind();
        String taskQueue = registry.setting(TASK_QUEUE_PERSISTENCE.defaultsTo(persistence == Persistence.FILE ? FILE : MEMORY));
        if (POSTGRES.equals(taskQueue) && persistence != Persistence.POSTGRES) {
            throw new IllegalStateException(TASK_QUEUE_PERSISTENCE.key() + "=postgres needs persistence.kind=postgres");
        }
        return taskQueue;
    }

    /**
     * Where the uploads go as set, else as the installation's {@link PersistenceSetting} says: an installation
     * in Postgres keeps its uploads in the database too, one on files and one in memory on files — no file
     * store keeps files in memory.
     */
    public static String fileStorePersistence(PluginRegistry registry) {
        Persistence persistence = registry.get(SettingService.class).get(PersistenceSetting.class).kind();
        String withPersistence = persistence == Persistence.POSTGRES ? POSTGRES : FILE;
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

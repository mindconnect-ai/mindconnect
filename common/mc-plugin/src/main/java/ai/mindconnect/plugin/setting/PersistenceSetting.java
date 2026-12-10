package ai.mindconnect.plugin.setting;

/**
 * Where a store keeps what it keeps, read per store with
 * {@code settingService.get(PersistenceSetting.class, "llm-traces")}: {@code persistence.llm-traces.kind},
 * else {@code persistence.kind} for every store, else the former {@code persistence}, else on files. Each
 * store plugin on the class path reads it and provides its store only for its own kind, so the class
 * path brings the candidates and this setting picks one; a store no plugin provides stays in memory.
 *
 * <p>The task queue and the uploads keep settings of their own ({@code task-queue.persistence},
 * {@code file-store.persistence}) and do not follow this one.
 *
 * @param kind       memory, file or postgres
 * @param datasource the data source a store in Postgres works on, by name; {@code null} for the default
 */
@SettingPrefix("persistence")
public record PersistenceSetting(@Formerly("persistence") @DefaultValue("file") Persistence kind, String datasource) {

    /** {@code kind}, on the default data source. */
    public static PersistenceSetting of(Persistence kind) {
        return new PersistenceSetting(kind, null);
    }

    /** This setting, on the data source named {@code datasource}; {@code null} for the default. */
    public PersistenceSetting withDatasource(String datasource) {
        return new PersistenceSetting(kind, datasource);
    }
}

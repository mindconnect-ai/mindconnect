package ai.mindconnect.workflow.persistence.pg;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.file.SnapshotSerializer;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@link WorkflowInstanceRepository} on Postgres, keyed by the repository's
 * partition. Written through the same {@link SnapshotSerializer} as the file
 * store, so the check that every variable survives a JSON round trip runs here too.
 */
public final class PgWorkflowInstanceRepository implements WorkflowInstanceRepository {

    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS mc_workflow_instance (
                partition_key TEXT NOT NULL,
                id            TEXT NOT NULL,
                workflow_name TEXT,
                status        TEXT,
                suspended_at  BIGINT,
                updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                doc           JSONB NOT NULL,
                PRIMARY KEY (partition_key, id)
            );
            CREATE INDEX IF NOT EXISTS mc_workflow_instance_workflow_name_idx
                ON mc_workflow_instance (partition_key, workflow_name);
            """;

    private final Sql sql;
    private final SnapshotSerializer serializer;
    private final Supplier<String> partition;

    public PgWorkflowInstanceRepository(DataSource dataSource, Supplier<String> partition, JsonMapperFactory json) {
        this(Sql.of(dataSource), partition, json);
    }

    /** @param json the host's mapper factory, so a snapshot's JSON knows the host's modules */
    public PgWorkflowInstanceRepository(Sql sql, Supplier<String> partition, JsonMapperFactory json) {
        this(sql, partition, new SnapshotSerializer(json));
    }

    public PgWorkflowInstanceRepository(Sql sql, Supplier<String> partition, SnapshotSerializer serializer) {
        if (partition == null) throw new IllegalArgumentException("A partition is required");
        this.sql = sql;
        this.serializer = serializer;
        this.partition = partition;
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}), the import marker's included. */
    public PgWorkflowInstanceRepository initSchema() {
        sql.execute(DDL);
        sql.execute(WorkflowFileImport.DDL);
        return this;
    }

    /**
     * Imports the snapshots a file store kept in {@code directory}, once, when this
     * partition has no row yet, so a run deleted here does not come back from its
     * file. A file that cannot be saved is skipped with a warning.
     *
     * @return how many instances were imported
     */
    public int importFiles(Path directory) {
        return WorkflowFileImport.once(sql, partition.get(), "mc_workflow_instance", directory,
                (file, name) -> {
                    WorkflowInstanceSnapshot snapshot = serializer.fromJson(read(file));
                    if (snapshot.getInstanceId() == null || snapshot.getInstanceId().isBlank()) {
                        snapshot.setInstanceId(name);
                    }
                    serializer.toJson(snapshot);   // refuses it here, before the transaction sees it
                    return snapshot;
                },
                (tx, snapshot) -> new PgWorkflowInstanceRepository(tx, partition, serializer).save(snapshot));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    @Override
    public String save(WorkflowInstanceSnapshot snapshot) {
        if (snapshot.getInstanceId() == null || snapshot.getInstanceId().isBlank()) {
            snapshot.setInstanceId(UUID.randomUUID().toString());
        }
        String json = serializer.toJson(snapshot);   // validates before anything touches the database
        sql.update("INSERT INTO mc_workflow_instance (partition_key, id, workflow_name, status, suspended_at, updated_at, doc) "
                        + "VALUES (?, ?, ?, ?, ?, now(), ?) ON CONFLICT (partition_key, id) DO UPDATE SET "
                        + "workflow_name = EXCLUDED.workflow_name, status = EXCLUDED.status, "
                        + "suspended_at = EXCLUDED.suspended_at, updated_at = now(), doc = EXCLUDED.doc",
                partition.get(), snapshot.getInstanceId(), snapshot.getWorkflowName(),
                snapshot.getStatus() == null ? null : snapshot.getStatus().name(),
                snapshot.getSuspendedAt(), Jsonb.of(json));
        return snapshot.getInstanceId();
    }

    @Override
    public Optional<WorkflowInstanceSnapshot> findById(String instanceId) {
        return sql.queryOne("SELECT doc FROM mc_workflow_instance WHERE partition_key = ? AND id = ?",
                row -> serializer.fromJson(row.string("doc")), partition.get(), instanceId);
    }

    @Override
    public List<WorkflowInstanceSnapshot> findByWorkflow(String workflowId) {
        // The stored id is a field of the document; an older run without it is found by its name, as before.
        return sql.query("SELECT doc FROM mc_workflow_instance WHERE partition_key = ? AND (doc->>'workflowId' = ?"
                        + " OR (doc->>'workflowId' IS NULL AND workflow_name = ?)) ORDER BY suspended_at DESC, id",
                row -> serializer.fromJson(row.string("doc")), partition.get(), workflowId, workflowId);
    }

    @Override
    public List<WorkflowInstanceSnapshot> findAll() {
        return sql.query("SELECT doc FROM mc_workflow_instance WHERE partition_key = ? ORDER BY suspended_at DESC, id",
                row -> serializer.fromJson(row.string("doc")), partition.get());
    }

    @Override
    public boolean delete(String instanceId) {
        return sql.update("DELETE FROM mc_workflow_instance WHERE partition_key = ? AND id = ?", partition.get(), instanceId) > 0;
    }
}

package ai.mindconnect.workflow.persistence.pg;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Jsonb;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.jackson.JacksonWorkflowSerializer;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * {@link WorkflowDataRepository} on Postgres, keyed by partition and id. Written
 * by the {@link JacksonWorkflowSerializer}, not a generic mapper, so a definition
 * reads back exactly as the same definition in a file would.
 */
public final class PgWorkflowDataRepository implements WorkflowDataRepository {

    private static final String DDL = """
            CREATE TABLE IF NOT EXISTS mc_workflow (
                partition_key TEXT NOT NULL,
                id            TEXT NOT NULL,
                name          TEXT,
                updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                doc           JSONB NOT NULL,
                PRIMARY KEY (partition_key, id)
            );
            """;

    private final Sql sql;
    private final JacksonWorkflowSerializer serializer;
    private final Supplier<String> partition;

    public PgWorkflowDataRepository(DataSource dataSource, Supplier<String> partition, JsonMapperFactory json) {
        this(Sql.of(dataSource), partition, json);
    }

    /** @param json the host's mapper factory, so a definition's JSON knows the host's modules */
    public PgWorkflowDataRepository(Sql sql, Supplier<String> partition, JsonMapperFactory json) {
        this(sql, partition, new JacksonWorkflowSerializer(WorkflowObjectMapperFactory.create(json)));
    }

    public PgWorkflowDataRepository(Sql sql, Supplier<String> partition, JacksonWorkflowSerializer serializer) {
        if (partition == null) throw new IllegalArgumentException("A partition is required");
        this.sql = sql;
        this.serializer = serializer;
        this.partition = partition;
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}), the import marker's included. */
    public PgWorkflowDataRepository initSchema() {
        sql.execute(DDL);
        sql.execute(WorkflowFileImport.DDL);
        return this;
    }

    /**
     * Imports the definitions a file store kept in {@code directory}, once, when
     * this partition has no row yet; a file that is not a workflow is skipped with a warning.
     *
     * @return how many definitions were imported
     */
    public int importFiles(Path directory) {
        return WorkflowFileImport.once(sql, partition.get(), "mc_workflow", directory,
                (file, id) -> new Imported(id, serializer.read(file)),
                (tx, wf) -> new PgWorkflowDataRepository(tx, partition, serializer).save(wf.id(), wf.workflow()));
    }

    private record Imported(String id, WorkflowData workflow) {
    }

    @Override
    public List<String> listIds() {
        return sql.query("SELECT id FROM mc_workflow WHERE partition_key = ? ORDER BY id", row -> row.string("id"), partition.get());
    }

    @Override
    public Optional<WorkflowData> findById(String id) {
        return sql.queryOne("SELECT doc FROM mc_workflow WHERE partition_key = ? AND id = ?",
                row -> serializer.read(row.string("doc")), partition.get(), id);
    }

    @Override
    public void save(String id, WorkflowData workflow) {
        sql.update("INSERT INTO mc_workflow (partition_key, id, name, updated_at, doc) VALUES (?, ?, ?, now(), ?) "
                        + "ON CONFLICT (partition_key, id) DO UPDATE SET name = EXCLUDED.name, updated_at = now(), doc = EXCLUDED.doc",
                partition.get(), id, workflow.getName(), Jsonb.of(serializer.write(workflow)));
    }

    @Override
    public boolean delete(String id) {
        return sql.update("DELETE FROM mc_workflow WHERE partition_key = ? AND id = ?", partition.get(), id) > 0;
    }

    @Override
    public boolean exists(String id) {
        return sql.scalar("SELECT count(*) FROM mc_workflow WHERE partition_key = ? AND id = ?", Long.class, partition.get(), id) > 0;
    }
}

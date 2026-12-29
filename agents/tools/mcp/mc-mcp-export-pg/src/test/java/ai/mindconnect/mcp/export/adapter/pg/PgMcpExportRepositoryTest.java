package ai.mindconnect.mcp.export.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * Exports survive in Postgres, each in the namespace it was saved in. Needs a real Postgres, or
 * skips itself ({@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}).
 */
class PgMcpExportRepositoryTest {

    private static final McpExportDefinition OFFICE = new McpExportDefinition("office", "Office tools.",
            List.of(ToolBinding.of("say").forTool("echo").withFixedParameters(Map.of("loud", true)), ToolBinding.of("read")),
            McpExportWorkspace.PER_USER);

    private Sql sql;
    private PgMcpExportRepository acme;
    private PgMcpExportRepository other;

    @BeforeEach
    void setUp() {
        PGSimpleDataSource database = new PGSimpleDataSource();
        database.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        database.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        database.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection connection = database.getConnection()) {
            assumeTrue(connection.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        sql = Sql.of(database);
        sql.execute("DROP TABLE IF EXISTS mc_mcp_export");
        acme = new PgMcpExportRepository(sql, ScopeSupplier.withHome(new Namespace("acme")), new ObjectMapper()).initSchema();
        other = new PgMcpExportRepository(sql, ScopeSupplier.withHome(new Namespace("other")), new ObjectMapper()).initSchema();
    }

    @Test
    void an_export_is_read_back_as_it_was_saved_and_replaced_by_one_of_its_name() {
        acme.save(OFFICE);
        McpExportDefinition changed = new McpExportDefinition("office", "", List.of(), McpExportWorkspace.NONE);

        assertThat(acme.findByName("office")).contains(OFFICE);
        acme.save(changed);
        assertThat(acme.findAll()).containsExactly(changed);
    }

    @Test
    void an_export_belongs_to_the_namespace_it_was_saved_in_and_is_gone_once_deleted() {
        acme.save(OFFICE);
        acme.save(new McpExportDefinition("archive", "", List.of(), McpExportWorkspace.NONE));

        assertThat(other.findAll()).isEmpty();
        assertThat(other.findByName("office")).isEmpty();
        other.deleteByName("office");
        assertThat(acme.findAll()).extracting(McpExportDefinition::name).containsExactly("archive", "office");
        acme.deleteByName("office");
        assertThat(acme.findByName("office")).isEmpty();
    }

    @Test
    void a_row_that_is_no_export_is_left_out_and_the_others_stay() {
        acme.save(OFFICE);
        sql.update("INSERT INTO mc_mcp_export (namespace, name, doc) SELECT namespace, 'Broken', "
                + "jsonb_set(doc, '{name}', '\"Broken\"') FROM mc_mcp_export WHERE name = 'office'");

        assertThat(acme.findAll()).containsExactly(OFFICE);
    }
}

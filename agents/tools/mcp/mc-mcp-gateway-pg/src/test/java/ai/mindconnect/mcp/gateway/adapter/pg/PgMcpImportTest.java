package ai.mindconnect.mcp.gateway.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpStoreFactory;
import ai.mindconnect.mcp.gateway.config.BundledMcpRegistrations;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static ai.mindconnect.mcp.gateway.adapter.pg.PgMcpServerRepositoryTest.registration;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * An installation that moves to Postgres has its MCP servers in files —
 * {@code <data>/<namespace>/system/mcp-servers/*.json}. Losing them on the
 * switch would drop every configured server, so each namespace's files are
 * imported when the store is built, and only the first time.
 */
class PgMcpImportTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace OTHER = new Namespace("other");
    private static final List<InitialData> BUNDLED = InitialData.fromClasspath(
            PgMcpImportTest.class.getClassLoader(), List.of("initial-data/mcp-servers/gmail.json"));

    @TempDir
    Path dataDir;

    private Sql sql;
    private PgMcpStoreFactory stores;

    @BeforeEach
    void setUp() {
        sql = TestDb.freshMcpTables();
        stores = new PgMcpStoreFactory(sql, dataDir, new FileMcpStoreFactory(dataDir, new JsonMapperFactory(List.of())), new JsonMapperFactory(List.of()));
    }

    @Test
    void a_namespaces_files_are_imported_on_first_use_and_kept() {
        FileMcpServerRepository files = new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of()));
        files.save(registration("gmail", "Gmail"));
        files.save(registration("files", "Files"));

        McpServerRepository imported = stores.serverRepository(ScopeSupplier.withHome(ACME));

        assertThat(imported.findAll()).isEqualTo(files.findAll());
        assertThat(files.findAll()).as("the files stay where they were").hasSize(2);
        assertThat(Files.exists(dataDir.resolve("acme/system/mcp-servers/gmail.json"))).isTrue();
    }

    @Test
    void the_import_happens_once() {
        FileMcpServerRepository files = new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of()));
        files.save(registration("gmail", "Gmail"));
        McpServerRepository first = stores.serverRepository(ScopeSupplier.withHome(ACME));

        // Deleted in Postgres, the file still there: a restart must not bring it back.
        first.deleteById(McpServerId.of("gmail"));
        files.save(registration("later", "Later"));

        assertThat(new PgMcpStoreFactory(sql, dataDir, new FileMcpStoreFactory(dataDir, new JsonMapperFactory(List.of())), new JsonMapperFactory(List.of())).serverRepository(ScopeSupplier.withHome(ACME)).findAll()).isEmpty();
    }

    @Test
    void a_namespace_already_in_postgres_imports_nothing() {
        new PgMcpServerRepository(sql, ScopeSupplier.withHome(ACME)).initSchema().save(registration("remote", "Remote"));
        new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of())).save(registration("gmail", "Gmail"));

        assertThat(stores.serverRepository(ScopeSupplier.withHome(ACME)).findAll())
                .extracting(McpServerRegistration::id).containsExactly(McpServerId.of("remote"));
    }

    @Test
    void a_namespace_imports_its_own_files_only() {
        new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of())).save(registration("gmail", "Gmail"));
        new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(OTHER), new JsonMapperFactory(List.of())).save(registration("files", "Files"));

        assertThat(stores.serverRepository(ScopeSupplier.withHome(ACME)).findAll())
                .extracting(McpServerRegistration::id).containsExactly(McpServerId.of("gmail"));
        assertThat(stores.serverRepository(ScopeSupplier.withHome(OTHER)).findAll())
                .extracting(McpServerRegistration::id).containsExactly(McpServerId.of("files"));
    }

    @Test
    void the_files_are_imported_before_the_bundled_registrations_are_seeded() {
        // Seeding writes into the table; had it come first, the namespace would
        // have a row and its files would never be imported.
        new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of())).save(registration("gmail", "My Gmail"));
        new FileMcpServerRepository(dataDir, ScopeSupplier.withHome(ACME), new JsonMapperFactory(List.of())).save(registration("files", "Files"));
        McpServerRepository acme = stores.serverRepository(ScopeSupplier.withHome(ACME));

        BundledMcpRegistrations.seed(acme, BUNDLED, new JsonMapperFactory(List.of()));

        assertThat(acme.findAll())
                .extracting(McpServerRegistration::displayName).containsExactly("Files", "My Gmail");
    }

    @Test
    void a_namespace_without_files_is_seeded_into_the_table() {
        McpServerRepository acme = stores.serverRepository(ScopeSupplier.withHome(ACME));

        BundledMcpRegistrations.seed(acme, BUNDLED, new JsonMapperFactory(List.of()));
        BundledMcpRegistrations.seed(acme, BUNDLED, new JsonMapperFactory(List.of()));

        assertThat(new PgMcpServerRepository(sql, ScopeSupplier.withHome(ACME)).findAll()).singleElement()
                .satisfies(r -> {
                    assertThat(r.displayName()).isEqualTo("Bundled Gmail");
                    assertThat(r.enabled()).isFalse();
                });
    }
}

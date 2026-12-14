package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.adapter.file.FileVectorStorePlugin;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.jackson.IdJsonModule;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The Postgres the tests run against, or a skipped test:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 * — a pgvector image, so the extension is there.
 *
 * <p>For a database <em>without</em> pgvector, {@link #withoutPgvector()} signs
 * in to a database of its own ({@code mc_novector}) as a role that is no
 * superuser: the {@code vector} extension is not installed there and is not a
 * trusted extension, so that role cannot create it — what a plain
 * {@code postgres:16-alpine} amounts to for the application.
 */
final class TestDb {

    static final String URL = System.getenv().getOrDefault(
            "MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    static final String USER = System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres");
    static final String PASSWORD = System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test");

    private static final String NO_VECTOR = "mc_novector";

    private TestDb() {
    }

    static DataSource requirePostgres() {
        DataSource ds = dataSource(URL, USER, PASSWORD);
        try (Connection c = ds.getConnection()) {
            assumeTrue(c.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable at " + URL + " — skipping");
        }
        return ds;
    }

    /** The JDBC URL of {@link #withoutPgvector()}, for an index definition naming that database. */
    static String withoutPgvectorUrl() {
        withoutPgvector();
        return URL.substring(0, URL.lastIndexOf('/') + 1) + NO_VECTOR;
    }

    /** The user of {@link #withoutPgvector()} — its password is the same. */
    static final String NO_VECTOR_USER = NO_VECTOR;

    /** A database without the {@code vector} extension, and a user that may not create it. */
    static DataSource withoutPgvector() {
        Sql admin = Sql.of(requirePostgres());
        if (admin.scalar("SELECT count(*) FROM pg_roles WHERE rolname = ?", Long.class, NO_VECTOR) == 0) {
            admin.execute("CREATE ROLE " + NO_VECTOR + " LOGIN NOSUPERUSER PASSWORD '" + NO_VECTOR + "'");
        }
        if (admin.scalar("SELECT count(*) FROM pg_database WHERE datname = ?", Long.class, NO_VECTOR) == 0) {
            admin.execute("CREATE DATABASE " + NO_VECTOR + " OWNER " + NO_VECTOR);
        }
        String url = URL.substring(0, URL.lastIndexOf('/') + 1) + NO_VECTOR;
        Sql.of(dataSource(url, USER, PASSWORD)).execute("DROP EXTENSION IF EXISTS vector CASCADE");
        return dataSource(url, NO_VECTOR, NO_VECTOR);
    }

    /** Removes what the vector stores of {@code namespace} keep in the database: registry, members, index rows, old tables. */
    static void forget(DataSource dataSource, Namespace namespace) {
        Sql sql = Sql.of(dataSource);
        for (String table : List.of("mc_vector_store_template", "mc_vector_store_instance",
                "mc_vector_store_member", "mc_vector_store_index", "mc_embedding", "mc_embedding_chat")) {
            if (sql.scalar("SELECT to_regclass(?)::text", String.class, table) != null) {
                sql.update("DELETE FROM " + table + " WHERE namespace = ?", namespace.value());
            }
        }
        String prefix = "vs_" + namespace.value().replaceAll("[^a-z0-9_]", "_") + "__";
        for (String table : sql.query("SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = current_schema() AND starts_with(table_name, ?)",
                row -> row.string("table_name"), prefix)) {
            sql.execute("DROP TABLE IF EXISTS " + table);
        }
    }

    /**
     * The vector stores of a runtime on {@code persistence}: the base, file and pgvector plugins, the
     * embedding services (a fake with fixed three-dimensional vectors), the data directory, a scope fixed to
     * {@code namespace} and, when given, {@code database} as every data source — plus the settings of
     * {@code settings}.
     */
    static VectorStoreService stores(Namespace namespace, Persistence persistence, DataSource database, Path dataDir,
                                     Map<Setting<String>, String> settings) {
        return registry(namespace, persistence, database, dataDir, settings).get(VectorStoreService.class);
    }

    static PluginRegistry registry(Namespace namespace, Persistence persistence, DataSource database, Path dataDir,
                                   Map<Setting<String>, String> settings) {
        LlmEmbeddingGateway embeddings = request -> request.texts().stream()
                .map(t -> t.contains("container") ? new float[]{1f, 0f, 0f} : new float[]{0f, 0f, 1f})
                .toList();
        LlmConfigRepository configs = new LlmConfigRepository() {
            @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
            @Override public Optional<LlmConfig> findByName(String name) {
                return Optional.of(LlmConfig.of(name, StandardLlmModelProvider.LM_STUDIO, "fake-model")
                        .withBaseUrl("http://unused"));
            }
            @Override public List<LlmConfig> findAll() { return List.of(); }
            @Override public void save(LlmConfig config) { }
            @Override public void deleteById(LlmConfigId id) { }
        };
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, dataDir);
        settings.forEach(registry::set);
        registry.get(SettingService.class).set(VectorStorePlugin.STORE, PersistenceSetting.of(persistence));
        if (database != null) {
            registry.provide(DataSourceService.class, () -> name -> database);
        }
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(namespace));
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of(new IdJsonModule())));
        registry.provide(LlmEmbeddingGateway.class, () -> embeddings);
        registry.provide(LlmConfigRepository.class, () -> configs);
        registry.install(new VectorStorePlugin());
        registry.install(new FileVectorStorePlugin());
        registry.install(new PgVectorStorePlugin());
        return registry;
    }

    private static DataSource dataSource(String url, String user, String password) {
        var ds = new PGSimpleDataSource();
        ds.setUrl(url);
        ds.setUser(user);
        ds.setPassword(password);
        return ds;
    }
}

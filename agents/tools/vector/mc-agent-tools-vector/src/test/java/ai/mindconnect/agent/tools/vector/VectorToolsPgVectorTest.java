package ai.mindconnect.agent.tools.vector;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.vectorstore.adapter.file.FileVectorStorePlugin;
import ai.mindconnect.vectorstore.adapter.pg.PgVectorStorePlugin;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The vector tools on the pgvector backend, end to end: the built-in index
 * the {@code vector-store.url/user/password} settings name keeps a store's
 * chunks in Postgres, an upsert lands as rows in that namespace's table, a search is a
 * cosine query against pgvector, a delete empties it. Everything above the
 * backend is what the memory-backed tests cover; this one is about the wiring
 * to a real database. Skipped without one (see {@code PgEmbeddingIndexTest}).
 */
class VectorToolsPgVectorTest {

    private static final String URL = System.getenv().getOrDefault(
            "MC_PGVECTOR_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    private static final String USER = System.getenv().getOrDefault("MC_PGVECTOR_TEST_USER", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("MC_PGVECTOR_TEST_PASSWORD", "test");

    private static final Namespace NS = new Namespace("pgtools");
    /** Where every store's chunks live: the embedding index, one table for all namespaces. */
    private static final String TABLE = "mc_embedding";

    private static final LlmEmbeddingGateway FAKE_EMBEDDINGS = request -> request.texts().stream()
            .map(t -> {
                if (t.contains("container")) return new float[]{1f, 0f, 0f};
                if (t.contains("finance")) return new float[]{0f, 1f, 0f};
                return new float[]{0f, 0f, 1f};
            }).toList();

    private static final LlmConfigRepository FAKE_CONFIGS = new LlmConfigRepository() {
        @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
        @Override public Optional<LlmConfig> findByName(String name) {
            return "embeddings".equals(name)
                    ? Optional.of(LlmConfig.of("embeddings", StandardLlmModelProvider.LM_STUDIO, "fake-model")
                            .withBaseUrl("http://unused"))
                    : Optional.empty();
        }
        @Override public List<LlmConfig> findAll() { return List.of(); }
        @Override public void save(LlmConfig config) { }
        @Override public void deleteById(LlmConfigId id) { }
    };

    @TempDir
    Path dir;

    private ToolEnvironment env;

    @BeforeEach
    void setUp() throws Exception {
        assumeTrue(reachable(), "no pgvector Postgres reachable — skipping");
        clearRows();
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.set(SharedSetting.DATA_DIRECTORY, dir);
        registry.get(SettingService.class).set(VectorStorePlugin.STORE, PersistenceSetting.of(Persistence.FILE));
        registry.set(VectorStorePlugin.URL, URL);
        registry.set(VectorStorePlugin.USER, USER);
        registry.set(VectorStorePlugin.PASSWORD, PASSWORD);
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(NS));
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of(new IdJsonModule())));
        registry.provide(LlmEmbeddingGateway.class, () -> FAKE_EMBEDDINGS);
        registry.provide(LlmConfigRepository.class, () -> FAKE_CONFIGS);
        registry.add(new VectorStorePlugin());
        registry.add(new FileVectorStorePlugin());
        registry.add(new PgVectorStorePlugin());
        VectorStoreService stores = registry.get(VectorStoreService.class);
        env = new ToolEnvironment() {
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> find(Class<T> type) {
                if (type == VectorStoreService.class) return Optional.of((T) stores);
                return type == LlmEmbeddingGateway.class ? Optional.of((T) FAKE_EMBEDDINGS) : Optional.empty();
            }
            @Override public Optional<String> findString(String key) {
                return Optional.empty();
            }
        };
    }

    @AfterEach
    void tearDown() throws Exception {
        if (env != null) clearRows();
    }

    @Test
    void theToolsUpsertSearchAndDeleteInPostgres() throws Exception {
        Tool upsert = tool(new VectorTools.UpsertFactory());
        Tool search = tool(new VectorTools.SearchFactory());
        Tool delete = tool(new VectorTools.DeleteFileFactory());

        String stored = answer(upsert, Map.of("store", "kb", "file_id", "doc1", "chunks", List.of(
                Map.of("text", "podman is a container engine", "title", "Intro"),
                Map.of("text", "the finance report shows growth"))));
        assertThat(stored).contains("Stored 2 chunk(s)");
        assertThat(rowsInTable()).as("the chunks are rows of the embedding index, under the namespace").isEqualTo(2);

        String found = answer(search, Map.of("store", "kb", "query", "how to run a container"));
        assertThat(found).contains("podman").contains("Intro").contains("doc1");
        assertThat(found.indexOf("podman")).isLessThan(found.indexOf("finance"));

        assertThat(answer(delete, Map.of("store", "kb", "file_id", "doc1"))).contains("Removed");
        assertThat(rowsInTable()).isZero();
        assertThat(answer(search, Map.of("store", "kb", "query", "container"))).contains("No results");
    }

    private Tool tool(VectorTools.BaseFactory factory) {
        factory.bind(env);
        assertThat(factory.isAvailable()).as("the vector stores are bound").isTrue();
        return factory.create(new ToolRequest(ToolBinding.of(factory.toolNames().iterator().next()), Optional.empty())).orElseThrow();
    }

    private static boolean reachable() {
        try (Connection c = DriverManager.getConnection(URL, USER, PASSWORD)) {
            return c.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }

    /** Clears this test's rows; on a fresh database the tables do not exist yet, the stores create them. */
    private static void clearRows() throws Exception {
        try (Connection c = DriverManager.getConnection(URL, USER, PASSWORD); Statement s = c.createStatement()) {
            for (String table : List.of(TABLE, "mc_vector_store_member")) {
                if (exists(s, table)) {
                    s.execute("DELETE FROM " + table + " WHERE namespace = '" + NS.value() + "'");
                }
            }
        }
    }

    private static boolean exists(Statement s, String table) throws Exception {
        try (ResultSet rs = s.executeQuery("SELECT to_regclass('" + table + "') IS NOT NULL")) {
            rs.next();
            return rs.getBoolean(1);
        }
    }

    private static long rowsInTable() throws Exception {
        try (Connection c = DriverManager.getConnection(URL, USER, PASSWORD); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT count(*) FROM " + TABLE + " WHERE namespace = '" + NS.value() + "'")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** The text {@code tool} answers {@code arguments} with. */
    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", tool.definition().name(), arguments))).text();
    }
}

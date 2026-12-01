package ai.mindconnect.llm.adapter.pg;

import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import ai.mindconnect.llm.management.domain.LlmCapability;
import java.util.Set;

/**
 * Against a real Postgres; skipped when none answers on 5433
 * ({@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}).
 */
class PgLlmConfigRepositoryTest {

    /** The stored form of configs and prices, as the application maps it. */
    private static final Json JSON = new Json(Json.defaults().mapper().copy().registerModule(new LlmJsonModule()));

    private static final String NS = "test";

    private Sql sql;
    private PgLlmConfigRepository repo;

    @BeforeEach
    void setUp() {
        sql = Sql.of(requirePostgres(), JSON);
        sql.execute("DROP TABLE IF EXISTS mc_llm_config");
        repo = new PgLlmConfigRepository(sql, LlmScopeSupplier.fixed(NS)).initSchema();
    }

    @Test
    void aRepositoryBoundToAnotherNamespaceSeesNothing() {
        PgLlmConfigRepository other = new PgLlmConfigRepository(sql, LlmScopeSupplier.fixed("other")).initSchema();
        LlmConfig config = LlmConfig.builder()
                .name("claude")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build();
        repo.save(config);

        assertThat(other.findById(config.id())).isEmpty();
        assertThat(other.findByName("claude")).isEmpty();
        assertThat(other.findAll()).isEmpty();
        other.deleteById(config.id());

        assertThat(repo.findById(config.id())).contains(config.withVersion(1L));
        assertThat(repo.findAll()).containsExactly(config.withVersion(1L));
    }

    @Test
    void aConfigSurvivesTheRoundTripUnchanged() {
        LlmConfig config = new LlmConfig(LlmConfigId.random(), "claude", StandardLlmModelProvider.ANTHROPIC,
                "claude-sonnet-5", "https://api.anthropic.com", "sk-secret", 0.3, 8192,
                Map.of("top_p", 0.9, "stop", List.of("END")), 200_000, false, null, null, null,
                LlmConfigType.CHAT,
                Set.of(LlmCapability.TOOL_CALLING,
                        LlmCapability.VISION), List.of(), null);
        repo.save(config);

        assertThat(repo.findById(config.id())).contains(config.withVersion(1L));
        assertThat(repo.findByName("claude")).contains(config.withVersion(1L));
    }

    @Test
    void savingAgainReplacesTheConfigAndItsName() {
        LlmConfig first = LlmConfig.builder()
                .name("local")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("qwen")
                .baseUrl("http://localhost:1234")
                .build();
        repo.save(first);
        LlmConfig renamed = new LlmConfig(first.id(), "local-qwen", first.provider(), "qwen-2",
                first.baseUrl(), first.apiKey(), 0.1, 1024, Map.of(), null, false, null, null, null, null, null, List.of(), null);
        repo.save(renamed);

        assertThat(repo.findAll()).containsExactly(renamed.withVersion(2L));
        assertThat(repo.findByName("local")).isEmpty();
        assertThat(repo.findByName("local-qwen")).contains(renamed.withVersion(2L));
    }

    @Test
    void findAllIsSortedByNameAndDeleteRemovesOne() {
        LlmConfig b = LlmConfig.builder()
                .name("b-ollama")
                .provider(StandardLlmModelProvider.OLLAMA)
                .model("llama3")
                .baseUrl("http://localhost:11434")
                .build();
        LlmConfig a = LlmConfig.builder()
                .name("a-claude")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build();
        repo.save(b);
        repo.save(a);

        assertThat(repo.findAll()).extracting(LlmConfig::name).containsExactly("a-claude", "b-ollama");
        repo.deleteById(b.id());
        assertThat(repo.findAll()).containsExactly(a.withVersion(1L));
        assertThat(repo.findById(b.id())).isEmpty();
        repo.deleteById(b.id()); // deleting what is gone is not an error
    }

    @Test
    void ofTwoConfigsWithOneNameTheSameOneIsFound_whicheverWasSavedLast() {
        LlmConfig one = LlmConfig.builder().name("twin").provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5").apiKey("key").build();
        LlmConfig other = LlmConfig.builder().name("twin").provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-opus-5").apiKey("key").build();
        repo.save(one);
        repo.save(other);
        LlmConfig found = repo.findByName("twin").orElseThrow();

        repo.save(found.withVersion(found.version()));

        assertThat(repo.findByName("twin")).get().extracting(LlmConfig::id).isEqualTo(found.id());
        assertThat(repo.findAll()).first().extracting(LlmConfig::id).isEqualTo(found.id());
    }

    @Test
    void anAliasResolvesThroughThePortsDefaultMethod() {
        LlmConfig target = LlmConfig.builder()
                .name("claude")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build();
        repo.save(target);
        repo.save(LlmConfig.alias("agent-default", "claude"));

        assertThat(repo.findResolvedByName("agent-default")).get()
                .extracting(LlmConfig::model).isEqualTo("claude-sonnet-5");
        assertThat(repo.findResolvedByName("nobody")).isEmpty();
    }

    @Test
    void initSchemaIsIdempotent() {
        repo.save(LlmConfig.alias("x", "y"));
        new PgLlmConfigRepository(Sql.of(requirePostgres(), JSON), LlmScopeSupplier.fixed(NS)).initSchema();
        assertThat(repo.findAll()).hasSize(1);
    }

    private static DataSource requirePostgres() {
        var ds = new PGSimpleDataSource();
        ds.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        ds.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        ds.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection c = ds.getConnection()) {
            assumeTrue(c.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        return ds;
    }
}

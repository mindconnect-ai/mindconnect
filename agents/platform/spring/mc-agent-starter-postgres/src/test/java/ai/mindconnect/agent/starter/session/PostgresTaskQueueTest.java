package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Under Postgres persistence this starter contributes the turns' task queue in the database as a plugin
 * of its own exactly where {@code mindconnect.task-queue.persistence} — or {@code mindconnect.task-queue.store},
 * its key of an earlier release, with {@code jdbc} — says {@code postgres}; else the queue stays in memory.
 * Needs a real Postgres ({@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie});
 * skipped without one. The refusals without Postgres are told in the session starter.
 */
class PostgresTaskQueueTest {

    private static final String URL = System.getenv().getOrDefault(
            "MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    private static final String USER = System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test");
    private static final String SCHEMA = "starter_task_queue_test";

    @TempDir
    Path dataDirectory;

    @BeforeEach
    void requirePostgres() {
        try (Connection c = DriverManager.getConnection(URL, USER, PASSWORD)) {
            assumeTrue(c.isValid(2));
            // A schema of its own, made anew: the tables of an older queue elsewhere in the database do not matter.
            c.createStatement().execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE; CREATE SCHEMA " + SCHEMA);
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable at " + URL + " — skipping");
        }
    }

    @Test
    void the_queue_is_in_the_database_where_it_is_asked_for() {
        assertThat(plugins("mindconnect.task-queue.persistence=postgres")).contains("task-queue-jdbc");
    }

    @Test
    void the_key_and_value_of_an_earlier_release_still_put_the_queue_in_the_database() {
        assertThat(plugins("mindconnect.task-queue.store=jdbc")).contains("task-queue-jdbc");
    }

    @Test
    void the_queue_stays_in_memory_on_postgres_unless_it_is_asked_for() {
        assertThat(plugins()).doesNotContain("task-queue-jdbc");
        assertThat(plugins("mindconnect.task-queue.store=jdbc", "mindconnect.task-queue.persistence=memory"))
                .doesNotContain("task-queue-jdbc");
    }

    private String plugins(String... properties) {
        StringBuilder installed = new StringBuilder();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PostgresPersistenceConfig.class, SessionAutoConfiguration.class))
                .withPropertyValues(
                        "mindconnect.persistence=postgres",
                        "mindconnect.datasource.url=" + URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA,
                        "mindconnect.datasource.username=" + USER,
                        "mindconnect.datasource.password=" + PASSWORD,
                        "mindconnect.datasource.pool-size=2",
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=starter-task-queue-test",
                        "mindconnect.migrations.enabled=false")
                .withPropertyValues(properties)
                .withBean(Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    installed.append(InstalledPlugins.of(context.getBean(PluginRegistry.class)));
                });
        return installed.toString();
    }
}

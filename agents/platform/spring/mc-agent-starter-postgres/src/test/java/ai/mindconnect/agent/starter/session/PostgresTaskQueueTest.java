package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.session.adapter.pg.JdbcTaskQueuePlugin;
import ai.mindconnect.agent.starter.postgres.PostgresPersistenceAutoConfiguration;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * Under Postgres persistence the turns' task queue is in the database exactly where {@code mindconnect.task-queue.persistence} — or {@code mindconnect.task-queue.store},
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

    /** The line {@link InstalledPlugins} writes for the plugin that provides the queue in the database. */
    private static final String IN_THE_DATABASE = TaskQueue.class.getName() + " <- task-queue-jdbc";

    @Test
    void the_queue_is_in_the_database_where_it_is_asked_for() {
        assertThat(plugins("mindconnect.task-queue.persistence=postgres")).contains(IN_THE_DATABASE);
    }

    @Test
    void the_key_and_value_of_an_earlier_release_still_put_the_queue_in_the_database() {
        assertThat(plugins("mindconnect.task-queue.store=jdbc")).contains(IN_THE_DATABASE);
    }

    @Test
    void the_queue_stays_in_memory_on_postgres_unless_it_is_asked_for() {
        assertThat(plugins()).doesNotContain(IN_THE_DATABASE);
        assertThat(plugins("mindconnect.task-queue.store=jdbc", "mindconnect.task-queue.persistence=memory"))
                .doesNotContain(IN_THE_DATABASE);
    }

    @Test
    void the_node_and_its_lease_are_read_from_the_properties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PostgresPersistenceAutoConfiguration.class, SessionAutoConfiguration.class))
                .withPropertyValues(properties())
                .withPropertyValues("mindconnect.task-queue.persistence=postgres",
                        "mindconnect.task-queue.node-id=node-a", "mindconnect.task-queue.lease=45s")
                .withBean(Plugin.class, PostgresTaskQueueTest::testModel)
                .run(context -> {
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.getSetting(JdbcTaskQueuePlugin.NODE_ID)).isEqualTo("node-a");
                    assertThat(registry.getSetting(JdbcTaskQueuePlugin.LEASE)).isEqualTo(Duration.ofSeconds(45));
                });
    }

    @Test
    void closing_the_application_closes_the_queue_in_the_database() {
        List<TaskQueue> queue = new ArrayList<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PostgresPersistenceAutoConfiguration.class, SessionAutoConfiguration.class))
                .withPropertyValues(properties())
                .withPropertyValues("mindconnect.task-queue.persistence=postgres")
                .withBean(Plugin.class, PostgresTaskQueueTest::testModel)
                .run(context -> queue.add(context.getBean(PluginRegistry.class).get(TaskQueue.class)));
        assertThatThrownBy(() -> queue.getFirst().submit(TaskSubmission.of("nobody-runs-this", Map.of())))
                .hasMessageContaining("closed");
    }

    private String plugins(String... properties) {
        StringBuilder installed = new StringBuilder();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PostgresPersistenceAutoConfiguration.class, SessionAutoConfiguration.class))
                .withPropertyValues(properties())
                .withPropertyValues(properties)
                .withBean(Plugin.class, PostgresTaskQueueTest::testModel)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    installed.append(InstalledPlugins.of(context.getBean(PluginRegistry.class)));
                });
        return installed.toString();
    }

    private String[] properties() {
        return new String[] {
                "mindconnect.persistence=postgres",
                "mindconnect.datasource.url=" + URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA,
                "mindconnect.datasource.username=" + USER,
                "mindconnect.datasource.password=" + PASSWORD,
                "mindconnect.datasource.pool-size=2",
                "mindconnect.data.base-dir=" + dataDirectory,
                "mindconnect.namespace=starter-task-queue-test",
                "mindconnect.migrations.enabled=false"};
    }

    private static Plugin testModel() {
        return Plugin.of("test-model", registry ->
                registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { }));
    }
}

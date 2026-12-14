package ai.mindconnect.agent.session.adapter.pg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * The queue in the database is there only where {@code task-queue.persistence} says {@code postgres}, and
 * closing the registry closes it. Against a real Postgres, or skipped:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 */
class JdbcTaskQueuePluginTest {

    private static final String SCHEMA = "jdbc_task_queue_plugin_test";

    private PGSimpleDataSource database;

    @BeforeEach
    void a_schema_of_its_own() {
        database = new PGSimpleDataSource();
        database.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        database.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        database.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection connection = database.getConnection()) {
            assumeTrue(connection.isValid(2));
            connection.createStatement().execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE; CREATE SCHEMA " + SCHEMA);
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        database.setCurrentSchema(SCHEMA);
    }

    @Test
    void closing_the_registry_closes_the_queue() {
        PluginRegistry registry = registry(Map.of("persistence", "postgres", "task-queue.persistence", "postgres"));
        TaskQueue queue = registry.get(TaskQueue.class);
        queue.submit(TaskSubmission.of("nobody-runs-this", Map.of()));

        registry.close();

        assertThatThrownBy(() -> queue.submit(TaskSubmission.of("nobody-runs-this", Map.of())))
                .hasMessageContaining("closed");
    }

    @Test
    void the_queue_is_not_in_the_database_unless_it_is_asked_for() {
        PluginRegistry registry = registry(Map.of("persistence", "postgres"));
        assertThat(registry.provides(TaskQueue.class)).isFalse();
        registry.close();
    }

    private PluginRegistry registry(Map<String, String> settings) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> key -> Optional.ofNullable(settings.get(key)));
        registry.provide(DataSource.class, () -> database);
        registry.install(new JacksonPlugin());
        registry.install(new JdbcTaskQueuePlugin());
        registry.start();
        return registry;
    }
}

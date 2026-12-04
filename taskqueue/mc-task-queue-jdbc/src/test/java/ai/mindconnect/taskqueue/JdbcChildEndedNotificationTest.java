package ai.mindconnect.taskqueue;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import org.postgresql.ds.PGSimpleDataSource;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The contract of {@link ChildEndedNotificationTest} on Postgres: every store an emptied table.
 * Skipped when no database answers, as {@code JdbcTaskStoreTest} is.
 */
class JdbcChildEndedNotificationTest extends ChildEndedNotificationTest {

    private static final String URL = System.getenv().getOrDefault(
            "MC_TASKQUEUE_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    private static final String USER = System.getenv().getOrDefault("MC_TASKQUEUE_TEST_USER", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("MC_TASKQUEUE_TEST_PASSWORD", "test");

    @Override
    TaskStore newStore() {
        assumeTrue(reachable(), "no Postgres reachable — skipping");
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(URL);
        dataSource.setUser(USER);
        dataSource.setPassword(PASSWORD);
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS mc_task");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return new JdbcTaskStore(dataSource, "node-1", Duration.ofMinutes(1), new JsonMapperFactory(List.of()))
                .initSchema();
    }

    private static boolean reachable() {
        try (var connection = DriverManager.getConnection(URL, USER, PASSWORD)) {
            return connection.isValid(2);
        } catch (Exception e) {
            return false;
        }
    }
}

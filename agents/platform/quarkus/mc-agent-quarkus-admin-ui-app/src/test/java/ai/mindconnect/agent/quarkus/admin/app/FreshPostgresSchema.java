package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.postgresql.Driver;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * A schema of its own in the test database for one start of the application, dropped afterwards. The database is
 * the one the other Postgres tests use
 * ({@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17}).
 */
public class FreshPostgresSchema implements QuarkusTestResourceLifecycleManager {

    static final String URL = System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres");
    static final String USER = System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres");
    static final String PASSWORD = System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test");

    private final String schema = "mc_quarkus_" + UUID.randomUUID().toString().replace("-", "");

    static Connection connection() throws SQLException {
        return connection(URL);
    }

    /** Opened by the driver itself: the driver manager hands out no driver another start of the application registered. */
    static Connection connection(String url) throws SQLException {
        Properties signIn = new Properties();
        signIn.setProperty("user", USER);
        signIn.setProperty("password", PASSWORD);
        return new Driver().connect(url, signIn);
    }

    @Override
    public Map<String, String> start() {
        execute("create schema " + schema);
        return Map.of(
                "mindconnect.persistence.kind", "postgres",
                "mindconnect.datasource.url", URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + schema,
                "mindconnect.datasource.username", USER,
                "mindconnect.datasource.password", PASSWORD,
                "test.postgres.schema", schema);
    }

    @Override
    public void stop() {
        execute("drop schema if exists " + schema + " cascade");
    }

    private static void execute(String sql) {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("The test database is not reachable at " + URL, e);
        }
    }
}

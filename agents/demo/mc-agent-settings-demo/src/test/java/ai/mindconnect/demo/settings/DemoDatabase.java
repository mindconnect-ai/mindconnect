package ai.mindconnect.demo.settings;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import ai.mindconnect.jdbc.plugin.DataSourceSetting;

/**
 * The Postgres the demos run against — {@code MC_JDBC_TEST_URL}, {@code MC_JDBC_TEST_USER} and
 * {@code MC_JDBC_TEST_PASSWORD}, by default {@code jdbc:postgresql://localhost:5433/postgres} — or a skipped
 * demo where none answers. Each call makes a schema of its own, so a demo starts empty however often it runs:
 * {@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}
 */
final class DemoDatabase {

    private static final String URL = System.getenv().getOrDefault("MC_JDBC_TEST_URL",
            "jdbc:postgresql://localhost:5433/postgres");
    static final String USER = System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres");
    static final String PASSWORD = System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test");

    private DemoDatabase() {
    }

    /** How to reach a new, empty schema: what an installation sets as {@code datasource.url} and so on. */
    static DataSourceSetting freshSchema() {
        return DataSourceSetting.of(freshSchemaUrl(), USER, PASSWORD);
    }

    /** The JDBC URL of a new, empty schema. */
    static String freshSchemaUrl() {
        String schema = "settings_demo_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + schema);
        } catch (SQLException e) {
            assumeTrue(false, "No Postgres answers at " + URL + ": skipped");
        }
        return URL + (URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }

    /** How many rows {@code table} holds in the schema of {@code database}. */
    static long rows(DataSourceSetting database, String table) throws SQLException {
        try (Connection connection = DriverManager.getConnection(database.url(), database.username(),
                database.password().value());
             Statement statement = connection.createStatement();
             var result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }
}

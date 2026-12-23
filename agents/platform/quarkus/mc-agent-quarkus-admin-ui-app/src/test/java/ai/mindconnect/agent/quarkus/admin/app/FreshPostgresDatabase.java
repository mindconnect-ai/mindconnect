package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

/**
 * A database of its own on the test server for one start of the application, dropped afterwards: the
 * {@code vector} extension is made per database, and its type is not seen from a schema of its own.
 */
public class FreshPostgresDatabase implements QuarkusTestResourceLifecycleManager {

    private final String database = "mc_quarkus_" + UUID.randomUUID().toString().replace("-", "");

    static Connection connection(String database) throws SQLException {
        return FreshPostgresSchema.connection(url(database));
    }

    private static String url(String database) {
        String server = FreshPostgresSchema.URL;
        int query = server.indexOf('?');
        String path = query < 0 ? server : server.substring(0, query);
        return path.substring(0, path.lastIndexOf('/') + 1) + database + (query < 0 ? "" : server.substring(query));
    }

    @Override
    public Map<String, String> start() {
        execute("create database " + database);
        return Map.of(
                "mindconnect.persistence.kind", "postgres",
                "mindconnect.datasource.url", url(database),
                "mindconnect.datasource.username", FreshPostgresSchema.USER,
                "mindconnect.datasource.password", FreshPostgresSchema.PASSWORD,
                "test.postgres.database", database);
    }

    @Override
    public void stop() {
        execute("drop database if exists " + database + " with (force)");
    }

    private static void execute(String sql) {
        try (Connection connection = FreshPostgresSchema.connection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("The test database is not reachable at " + FreshPostgresSchema.URL, e);
        }
    }
}

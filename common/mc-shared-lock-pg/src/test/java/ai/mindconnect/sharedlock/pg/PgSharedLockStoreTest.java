package ai.mindconnect.sharedlock.pg;

import ai.mindconnect.sharedlock.SharedLockStore;
import ai.mindconnect.sharedlock.SharedLockStoreContract;
import org.junit.jupiter.api.BeforeEach;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The contract against a real Postgres, or skipped
 * ({@code podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie}).
 * Leases run on the database clock, so time passes by sleeping.
 */
class PgSharedLockStoreTest extends SharedLockStoreContract {

    private DataSource dataSource;

    @BeforeEach
    void requirePostgres() throws Exception {
        var ds = new PGSimpleDataSource();
        ds.setUrl(System.getenv().getOrDefault("MC_JDBC_TEST_URL", "jdbc:postgresql://localhost:5433/postgres"));
        ds.setUser(System.getenv().getOrDefault("MC_JDBC_TEST_USER", "postgres"));
        ds.setPassword(System.getenv().getOrDefault("MC_JDBC_TEST_PASSWORD", "test"));
        try (Connection c = ds.getConnection()) {
            assumeTrue(c.isValid(2));
        } catch (Exception e) {
            assumeTrue(false, "no Postgres reachable — skipping");
        }
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS mc_shared_lock");
        }
        dataSource = ds;
    }

    @Override
    protected SharedLockStore store() {
        return new PgSharedLockStore(dataSource).initSchema();
    }

    /** Another node on the same database. */
    @Override
    protected SharedLockStore sibling() {
        locks();
        return new PgSharedLockStore(dataSource);
    }

    @Override
    protected void passTime(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

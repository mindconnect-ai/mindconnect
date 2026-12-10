package ai.mindconnect.sharedlock.pg;

import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.sharedlock.SharedLockStore;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link SharedLockStore} on Postgres, for nodes that share a database: one row
 * per lock in {@code mc_shared_lock}, every operation a single statement that
 * compares and sets. Acquiring is an insert that, on conflict, only overwrites
 * a row whose lease has run out; renew and release only touch the row that
 * still carries the caller's token.
 *
 * <p>Leases are judged by the database clock ({@code clock_timestamp()}), never
 * the caller's, so the nodes need not agree on the time. A row stays after its
 * lease ends — an expired row is a free lock — and is deleted only on release.
 */
public final class PgSharedLockStore implements SharedLockStore {

    private static final String LEASE_END = "clock_timestamp() + ? * interval '1 millisecond'";

    private final Sql sql;

    public PgSharedLockStore(DataSource dataSource) {
        this.sql = Sql.of(dataSource);
    }

    /** Runs the idempotent DDL ({@code CREATE TABLE IF NOT EXISTS …}). */
    public PgSharedLockStore initSchema() {
        sql.executeResource(PgSharedLockStore.class, "schema-shared-lock-postgres.sql");
        return this;
    }

    @Override
    public Optional<String> acquire(String id, String key, Duration lease) {
        String token = UUID.randomUUID().toString();
        int taken = sql.update("INSERT INTO mc_shared_lock (id, key, token, expires_at) VALUES (?, ?, ?, " + LEASE_END + ") "
                + "ON CONFLICT (id, key) DO UPDATE SET token = EXCLUDED.token, expires_at = EXCLUDED.expires_at "
                + "WHERE mc_shared_lock.expires_at <= clock_timestamp()",
                id, key, token, lease.toMillis());
        return taken > 0 ? Optional.of(token) : Optional.empty();
    }

    @Override
    public boolean renew(String id, String key, String token, Duration lease) {
        return sql.update("UPDATE mc_shared_lock SET expires_at = " + LEASE_END
                + " WHERE id = ? AND key = ? AND token = ? AND expires_at > clock_timestamp()",
                lease.toMillis(), id, key, token) > 0;
    }

    @Override
    public boolean release(String id, String key, String token) {
        return sql.queryOne("DELETE FROM mc_shared_lock WHERE id = ? AND key = ? AND token = ? "
                        + "RETURNING expires_at > clock_timestamp()",
                row -> row.raw().getBoolean(1), id, key, token)
                .orElse(false);
    }

    @Override
    public Optional<Instant> heldUntil(String id, String key) {
        return sql.queryOne("SELECT expires_at FROM mc_shared_lock "
                        + "WHERE id = ? AND key = ? AND expires_at > clock_timestamp()",
                row -> row.instant("expires_at"), id, key);
    }
}

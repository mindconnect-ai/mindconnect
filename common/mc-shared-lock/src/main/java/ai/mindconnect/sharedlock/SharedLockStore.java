package ai.mindconnect.sharedlock;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Mutual exclusion between workers that do NOT share a process: one node writes
 * to a directory, calls an API that tolerates a single caller, or runs a job
 * that must not run twice — and the others wait or move on.
 *
 * <p>A holder can die mid-work, and a store cannot tell a live holder from a
 * dead one. So a lock is never held outright, only for a {@code lease} — long
 * work keeps it by {@link #renew renewing}, and a holder that stops renewing
 * loses it. That
 * is what makes the lock survive a node that never comes back, and it is why
 * a lease is not optional here.
 *
 * <p>{@link #acquire} answers with a TOKEN rather than a boolean, and
 * renew/release demand it back. Without one, a holder whose lease expired
 * while it was paused would happily release the lock a second holder now
 * owns — the classic way a distributed lock hands the same work to two nodes.
 * The token does not stop a zombie from writing to the protected resource.
 *
 * <p>Acquiring never blocks: it either gets the lock now or does not. Waiting
 * is a policy for the caller — retry, schedule a later attempt, or give up —
 * and a task queue whose workers park instead of blocking should not grow a
 * blocking primitive at its center. (A store may wait a few microseconds for
 * its own bookkeeping, never for another holder.)
 *
 * <p>{@code id} groups the locks of one owner — a job, a crawl, a tenant —
 * and {@code key} names the resource within it; a lock is the pair. Three
 * implementations: {@code InMemorySharedLockStore} (one process),
 * {@code FileSharedLockStore} in {@code mc-shared-lock-file} (processes on one
 * machine or a shared directory) and {@code PgSharedLockStore} in
 * {@code mc-shared-lock-pg} (nodes sharing a Postgres).
 */
public interface SharedLockStore {

    /**
     * Takes the lock on {@code key} under {@code id} for {@code lease}, if it
     * is free — or held by nobody any more, an expired lease counting as free.
     *
     * @return the token identifying this holder, empty when someone else holds it
     */
    Optional<String> acquire(String id, String key, Duration lease);

    /**
     * "Still working": extends the lease by {@code lease} from now.
     *
     * @return false when the lock is gone — expired, or already taken over.
     *         The caller must stop treating itself as the holder
     */
    boolean renew(String id, String key, String token, Duration lease);

    /**
     * Hands the lock back early instead of waiting out the lease.
     *
     * @return false when {@code token} was not the current holder — someone
     *         else's lock stays untouched — or its lease had already run out
     */
    boolean release(String id, String key, String token);

    /** When the current lease runs out, empty when the lock is free — for an ops view. */
    Optional<Instant> heldUntil(String id, String key);
}

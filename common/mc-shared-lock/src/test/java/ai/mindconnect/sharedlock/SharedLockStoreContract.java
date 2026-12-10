package ai.mindconnect.sharedlock;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What every {@link SharedLockStore} does, whatever holds the locks. The lock's
 * whole job is to survive a holder that never comes back, so most cases are
 * about the lease; a store with a steerable clock lets time pass without
 * waiting, one on a database clock sleeps.
 */
public abstract class SharedLockStoreContract {

    /** Long enough that nothing in a test runs out by accident. */
    protected static final Duration LEASE = Duration.ofSeconds(30);

    /** Short enough that a store on a real clock can wait it out. */
    protected static final Duration SHORT = Duration.ofMillis(600);

    private static final Duration PAST_SHORT = SHORT.plusMillis(200);

    private SharedLockStore store;

    /** An empty store; called once per test. */
    protected abstract SharedLockStore store();

    /** Lets {@code duration} pass on the clock the store judges leases by. */
    protected abstract void passTime(Duration duration);

    /**
     * A second store on the same locks as {@link #store()} — another instance
     * on the same directory or database, as another process would open it.
     * The default is the same instance.
     */
    protected SharedLockStore sibling() {
        return locks();
    }

    /** The store of this test. */
    protected final SharedLockStore locks() {
        if (store == null) {
            store = store();
        }
        return store;
    }

    @Test
    void only_one_holder_at_a_time() {
        assertThat(locks().acquire("crawl-1", "out-dir", LEASE)).isPresent();
        assertThat(locks().acquire("crawl-1", "out-dir", LEASE)).isEmpty();
        assertThat(sibling().acquire("crawl-1", "out-dir", LEASE)).isEmpty();
    }

    @Test
    void a_dead_holder_loses_the_lock_when_its_lease_runs_out() {
        String token = locks().acquire("crawl-1", "out-dir", SHORT).orElseThrow();

        passTime(PAST_SHORT);                              // the holder never came back

        assertThat(locks().heldUntil("crawl-1", "out-dir")).isEmpty();
        assertThat(sibling().acquire("crawl-1", "out-dir", LEASE)).isPresent();
        // and it must learn that it is no longer the holder
        assertThat(locks().renew("crawl-1", "out-dir", token, LEASE)).isFalse();
    }

    @Test
    void an_expired_lease_cannot_be_renewed_or_released_even_when_nobody_took_it() {
        String token = locks().acquire("crawl-1", "out-dir", SHORT).orElseThrow();

        passTime(PAST_SHORT);

        assertThat(locks().renew("crawl-1", "out-dir", token, LEASE)).isFalse();
        assertThat(locks().release("crawl-1", "out-dir", token)).isFalse();
        assertThat(locks().acquire("crawl-1", "out-dir", LEASE)).isPresent();
    }

    @Test
    void renewing_keeps_the_lock_past_the_original_lease() {
        String token = locks().acquire("crawl-1", "out-dir", SHORT).orElseThrow();

        passTime(SHORT.multipliedBy(2).dividedBy(3));
        assertThat(locks().renew("crawl-1", "out-dir", token, SHORT)).isTrue();
        passTime(SHORT.multipliedBy(2).dividedBy(3));      // past the FIRST lease

        assertThat(sibling().acquire("crawl-1", "out-dir", LEASE)).isEmpty();
        assertThat(locks().heldUntil("crawl-1", "out-dir")).isPresent();
    }

    @Test
    void a_late_holder_can_neither_release_nor_renew_the_lock_someone_else_now_owns() {
        String stale = locks().acquire("crawl-1", "out-dir", SHORT).orElseThrow();
        passTime(PAST_SHORT);
        String fresh = sibling().acquire("crawl-1", "out-dir", LEASE).orElseThrow();

        assertThat(fresh).isNotEqualTo(stale);
        assertThat(locks().release("crawl-1", "out-dir", stale)).isFalse();
        assertThat(locks().renew("crawl-1", "out-dir", stale, LEASE)).isFalse();
        assertThat(locks().heldUntil("crawl-1", "out-dir")).isPresent();   // still held

        assertThat(sibling().renew("crawl-1", "out-dir", fresh, LEASE)).isTrue();
        assertThat(locks().release("crawl-1", "out-dir", fresh)).isTrue();
        assertThat(locks().heldUntil("crawl-1", "out-dir")).isEmpty();
    }

    @Test
    void a_wrong_token_changes_nothing() {
        String token = locks().acquire("crawl-1", "out-dir", LEASE).orElseThrow();

        assertThat(locks().renew("crawl-1", "out-dir", "not-the-token", LEASE)).isFalse();
        assertThat(locks().release("crawl-1", "out-dir", "not-the-token")).isFalse();
        assertThat(locks().release("crawl-1", "other-dir", token)).isFalse();

        assertThat(locks().heldUntil("crawl-1", "out-dir")).isPresent();
    }

    @Test
    void keys_and_ids_do_not_collide() {
        assertThat(locks().acquire("crawl-1", "out-dir", LEASE)).isPresent();
        assertThat(locks().acquire("crawl-1", "other-dir", LEASE)).isPresent();
        assertThat(locks().acquire("crawl-2", "out-dir", LEASE)).isPresent();
        assertThat(locks().acquire("crawl-1 out", "dir", LEASE)).isPresent();
        assertThat(locks().acquire("Crawl-1", "out-dir", LEASE)).isPresent();
        assertThat(locks().acquire("crawl-1", "../../etc/passwd", LEASE)).isPresent();
    }

    @Test
    void releasing_frees_it_immediately() {
        String token = locks().acquire("crawl-1", "out-dir", LEASE).orElseThrow();
        assertThat(locks().release("crawl-1", "out-dir", token)).isTrue();
        assertThat(locks().heldUntil("crawl-1", "out-dir")).isEmpty();

        Optional<String> next = sibling().acquire("crawl-1", "out-dir", LEASE);
        assertThat(next).isPresent();
        assertThat(next.orElseThrow()).isNotEqualTo(token);
    }

    @Test
    void held_until_is_seen_by_every_store_on_the_same_locks() {
        assertThat(locks().heldUntil("crawl-1", "out-dir")).isEmpty();
        locks().acquire("crawl-1", "out-dir", LEASE).orElseThrow();

        assertThat(sibling().heldUntil("crawl-1", "out-dir")).isPresent();
    }

    @Test
    void of_many_racers_for_a_free_lock_exactly_one_wins() throws Exception {
        assertThat(race("free", 16)).isEqualTo(1);
    }

    @Test
    void of_many_racers_for_an_expired_lock_exactly_one_takes_it_over() throws Exception {
        String stale = locks().acquire("crawl-1", "expired", SHORT).orElseThrow();
        passTime(PAST_SHORT);

        assertThat(race("expired", 16)).isEqualTo(1);
        assertThat(locks().release("crawl-1", "expired", stale)).isFalse();
        assertThat(locks().renew("crawl-1", "expired", stale, LEASE)).isFalse();
        assertThat(locks().heldUntil("crawl-1", "expired")).isPresent();
    }

    @Test
    void competing_threads_never_hold_the_lock_together() throws Exception {
        int threads = 8;
        int rounds = 25;
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger overlaps = new AtomicInteger();
        AtomicInteger turns = new AtomicInteger();
        SharedLockStore[] stores = {locks(), sibling()};
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> running = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                SharedLockStore mine = stores[t % 2];
                running.add(pool.submit(() -> {
                    for (int held = 0; held < rounds; ) {
                        Optional<String> token = mine.acquire("crawl-1", "contested", LEASE);
                        if (token.isEmpty()) {
                            Thread.yield();
                            continue;
                        }
                        if (inside.incrementAndGet() != 1) {
                            overlaps.incrementAndGet();
                        }
                        Thread.yield();                    // give an intruder the chance to show up
                        turns.incrementAndGet();
                        inside.decrementAndGet();
                        if (!mine.release("crawl-1", "contested", token.get())) {
                            overlaps.incrementAndGet();
                        }
                        held++;
                    }
                    return null;
                }));
            }
            for (Future<?> f : running) {
                f.get();
            }
        }
        assertThat(overlaps.get()).isZero();
        assertThat(turns.get()).isEqualTo(threads * rounds);
    }

    /** Lets {@code racers} threads, every second one on the sibling store, acquire one key at once; answers how many won. */
    private int race(String key, int racers) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(racers);
        AtomicInteger winners = new AtomicInteger();
        SharedLockStore[] stores = {locks(), sibling()};
        for (int i = 0; i < racers; i++) {
            SharedLockStore mine = stores[i % 2];
            Thread.ofPlatform().start(() -> {
                try {
                    start.await();
                    if (mine.acquire("crawl-1", key, LEASE).isPresent()) {
                        winners.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        return winners.get();
    }
}

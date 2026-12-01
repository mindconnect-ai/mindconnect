package ai.mindconnect.lock.memory;

import ai.mindconnect.lock.SharedLockStore;
import ai.mindconnect.lock.SharedLockStoreContract;
import ai.mindconnect.lock.TestClock;

import java.time.Duration;

class InMemorySharedLockStoreTest extends SharedLockStoreContract {

    private final TestClock clock = new TestClock();

    @Override
    protected SharedLockStore store() {
        return new InMemorySharedLockStore(clock);
    }

    @Override
    protected void passTime(Duration duration) {
        clock.advance(duration);
    }
}

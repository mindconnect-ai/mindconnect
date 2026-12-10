package ai.mindconnect.sharedlock.memory;

import ai.mindconnect.sharedlock.SharedLockStore;
import ai.mindconnect.sharedlock.SharedLockStoreContract;
import ai.mindconnect.sharedlock.TestClock;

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

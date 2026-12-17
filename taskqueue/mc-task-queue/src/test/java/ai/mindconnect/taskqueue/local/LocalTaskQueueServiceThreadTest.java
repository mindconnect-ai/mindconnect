package ai.mindconnect.taskqueue.local;

import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The queue's own threads serve every caller: a queue made inside one caller's call does not hand
 * what that call's thread carries (an inheritable thread-local, such as a bound scope) to the tasks
 * of others.
 */
class LocalTaskQueueServiceThreadTest {

    private static final InheritableThreadLocal<String> CALLER = new InheritableThreadLocal<>();

    @Test
    void aQueueMadeInsideACallersCallRunsLaterTasksWithoutThatCallersContext() throws Exception {
        AtomicReference<LocalTaskQueue> made = new AtomicReference<>();
        Thread call = Thread.ofPlatform().unstarted(() -> {
            CALLER.set("alice");
            made.set(new LocalTaskQueue(new InMemoryTaskStore()));
        });
        call.start();
        call.join();
        LocalTaskQueue queue = made.get();
        try {
            AtomicReference<String> seen = new AtomicReference<>("unset");
            queue.register("job", ctx -> {
                seen.set(CALLER.get());
                return TaskOutcome.done("ok");
            });

            String id = queue.submit(TaskSubmission.of("job", Map.of()));
            TaskRecord done = queue.await(id, Duration.ofSeconds(5));

            assertThat(done.status()).isEqualTo(TaskStatus.COMPLETED);
            assertThat(seen.get()).as("the task thread kept nothing of the call that made the queue").isNull();
        } finally {
            queue.close();
        }
    }
}

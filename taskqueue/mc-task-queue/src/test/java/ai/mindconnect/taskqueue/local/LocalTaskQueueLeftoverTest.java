package ai.mindconnect.taskqueue.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueueException;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * What a queue keeps in memory goes when it is no longer needed: an await that gave up leaves no
 * future behind for a task that may never end, and a retention of zero keeps finished records for good.
 */
@Timeout(30)
class LocalTaskQueueLeftoverTest {

    @Test
    void an_await_that_times_out_leaves_nothing_behind_and_another_await_still_gets_the_end() throws Exception {
        try (LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore())) {
            queue.register("slow", ctx -> {
                Thread.sleep(Duration.ofSeconds(20));      // until it is cancelled
                return TaskOutcome.done("late");
            });
            String id = queue.submit(TaskSubmission.of("slow", Map.of()));

            assertThatThrownBy(() -> queue.await(id, Duration.ofMillis(50))).isInstanceOf(TaskQueueException.class);
            assertThat(queue.awaitedTaskCount()).isZero();

            Thread waiter = Thread.ofVirtual().start(() -> queue.await(id, Duration.ofSeconds(10)));
            while (queue.awaitedTaskCount() == 0) {
                Thread.sleep(5);
            }
            assertThatThrownBy(() -> queue.await(id, Duration.ofMillis(20))).isInstanceOf(TaskQueueException.class);
            assertThat(queue.awaitedTaskCount()).isEqualTo(1);
            queue.cancel(id);
            waiter.join();
            assertThat(queue.awaitedTaskCount()).isZero();
        }
    }

    @Test
    void a_retention_of_zero_or_less_keeps_finished_records_for_good() throws Exception {
        InMemoryTaskStore store = new InMemoryTaskStore();
        try (LocalTaskQueue queue = new LocalTaskQueue(store).withRetention(Duration.ZERO)
                .withMaintenanceInterval(Duration.ofMillis(20))) {
            queue.register("noop", ctx -> TaskOutcome.done("ok"));
            String id = queue.submit(TaskSubmission.of("noop", Map.of()));
            queue.await(id, Duration.ofSeconds(5));
            queue.withRetention(Duration.ofSeconds(-1));

            Thread.sleep(200);

            assertThat(store.byStatus(TaskStatus.COMPLETED, 10)).hasSize(1);
        }
    }
}

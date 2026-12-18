package ai.mindconnect.taskqueue.local;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * Stopping a running task: politely through its cancel hook first, by interrupting its thread only
 * when it has not ended within the grace period — or at once when it registered no hook.
 */
class CancelStagesTest {

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());

    @AfterEach
    void tearDown() {
        queue.close();
    }

    @Test
    void a_worker_with_a_cancel_hook_finishes_its_own_work_on_a_thread_that_is_not_interrupted() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch hooked = new CountDownLatch(1);
        AtomicBoolean interruptedWhileFinishing = new AtomicBoolean(true);
        AtomicBoolean interruptedWhenTold = new AtomicBoolean(true);
        queue.withCancelGrace(Duration.ofSeconds(30)).addListener(new TaskListener() {
            @Override
            public void onTerminal(TaskRecord record) {
                interruptedWhenTold.set(Thread.currentThread().isInterrupted());
            }
        });
        queue.register("polite", ctx -> {
            ctx.onCancel(hooked::countDown);
            started.countDown();
            hooked.await();
            // The work a stopped worker still has to do: it sleeps, as a lock or a write would block.
            TimeUnit.MILLISECONDS.sleep(100);
            interruptedWhileFinishing.set(Thread.currentThread().isInterrupted());
            return TaskOutcome.done("stopped by itself");
        });

        String id = queue.submit(TaskSubmission.of("polite", Map.of()));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        queue.cancel(id);

        assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.CANCELLED);
        assertThat(interruptedWhileFinishing).isFalse();
        assertThat(interruptedWhenTold).isFalse();
    }

    @Test
    void a_worker_that_ignores_its_cancel_hook_is_interrupted_after_the_grace_period() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        queue.withCancelGrace(Duration.ofMillis(200));
        queue.register("deaf", ctx -> {
            ctx.onCancel(() -> { });
            started.countDown();
            try {
                TimeUnit.SECONDS.sleep(60);       // blocking work the hook does not reach
            } catch (InterruptedException e) {
                interrupted.set(true);
                throw e;
            }
            return TaskOutcome.done("never");
        });

        String id = queue.submit(TaskSubmission.of("deaf", Map.of()));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        long before = System.nanoTime();
        queue.cancel(id);

        assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.CANCELLED);
        assertThat(interrupted).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - before)).isGreaterThanOrEqualTo(Duration.ofMillis(200));
    }

    @Test
    void a_worker_without_a_cancel_hook_is_interrupted_at_once() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        queue.withCancelGrace(Duration.ofSeconds(30));
        queue.register("blocking", ctx -> {
            started.countDown();
            TimeUnit.SECONDS.sleep(60);
            return TaskOutcome.done("never");
        });

        String id = queue.submit(TaskSubmission.of("blocking", Map.of()));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        queue.cancel(id);

        assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void what_breaks_while_a_task_stops_by_itself_is_logged_not_swallowed() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch hooked = new CountDownLatch(1);
        queue.register("breaking", ctx -> {
            ctx.onCancel(hooked::countDown);
            started.countDown();
            hooked.await();
            throw new IllegalStateException("could not store the partial answer");
        });
        PrintStream err = System.err;
        ByteArrayOutputStream logged = new ByteArrayOutputStream();
        System.setErr(new PrintStream(logged, true));
        try {
            String id = queue.submit(TaskSubmission.of("breaking", Map.of()));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            queue.cancel(id);
            assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.CANCELLED);
        } finally {
            System.setErr(err);
        }
        assertThat(logged.toString()).contains("failed while it stopped after a cancel")
                .contains("could not store the partial answer");
    }
}

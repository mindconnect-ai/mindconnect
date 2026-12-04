package ai.mindconnect.taskqueue;

import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A task that turns terminal tells its parent, in the same step: the parent
 * finds {@link TaskNotification#childEnded} in its mailbox and is woken after
 * every child, not only after the last.
 *
 * <p>Most tests drive the store by hand — claim, suspend, finish — so that
 * every step is the one named; the last two run a queue on it.
 */
class ChildEndedNotificationTest {

    private TaskStore store;

    @BeforeEach
    void setUp() {
        store = newStore();
    }

    /** A new, empty store; the stores of other modules extend this class and answer with their own. */
    TaskStore newStore() {
        return new InMemoryTaskStore();
    }

    @Test
    void aParentParkedOnTwoChildrenIsWokenByEachThatEnds() {
        running("parent", null);
        submitted("a", "parent");
        submitted("b", "parent");
        assertThat(store.suspend("parent", TaskOutcome.suspendUntilChildren()).status())
                .isEqualTo(TaskStatus.SUSPENDED);

        List<TaskRecord> wokenByFirst = store.finish(claim("a").completed("done"));

        assertThat(wokenByFirst).extracting(TaskRecord::id).containsExactly("parent");
        TaskRecord parent = claim("parent");
        assertThat(parent.waitingFor()).containsExactly("b");
        assertThat(store.drainNotifications("parent"))
                .singleElement()
                .satisfies(mail -> {
                    assertThat(mail.tellsChildEnded()).isTrue();
                    assertThat(mail.fromTaskId()).isEqualTo("a");
                });

        assertThat(store.suspend("parent", TaskOutcome.suspendUntilChildren()).status())
                .isEqualTo(TaskStatus.SUSPENDED);
        List<TaskRecord> wokenBySecond = store.finish(claim("b").completed("done"));

        // The last child wakes the parent as the one it waited for and as mail: once, with one message.
        assertThat(wokenBySecond).extracting(TaskRecord::id).containsExactly("parent");
        parent = claim("parent");
        assertThat(parent.waitingFor()).isEmpty();
        assertThat(store.drainNotifications("parent"))
                .singleElement()
                .satisfies(mail -> assertThat(mail.fromTaskId()).isEqualTo("b"));
    }

    @Test
    void theMailWaitsForARunningParentAndRefusesItsPark() {
        running("parent", null);
        submitted("a", "parent");

        List<TaskRecord> woken = store.finish(claim("a").completed("done"));

        assertThat(woken).isEmpty();
        TaskRecord parent = store.find("parent").orElseThrow();
        assertThat(parent.status()).isEqualTo(TaskStatus.RUNNING);
        assertThat(parent.notifications()).singleElement().matches(TaskNotification::tellsChildEnded);

        assertThat(store.suspend("parent", TaskOutcome.suspendUntilNotified()).status())
                .isEqualTo(TaskStatus.QUEUED);
    }

    @Test
    void aTerminalParentAMissingOneAndNoParentAtAllHearNothing() {
        running("parent", null);
        submitted("a", "parent");
        submitted("orphan", "gone");
        submitted("root", null);
        store.finish(store.find("parent").orElseThrow().completed("done"));

        assertThat(store.finish(claim("a").completed("done"))).isEmpty();
        assertThat(store.finish(claim("orphan").completed("done"))).isEmpty();
        assertThat(store.finish(claim("root").completed("done"))).isEmpty();

        TaskRecord parent = store.find("parent").orElseThrow();
        assertThat(parent.status()).isEqualTo(TaskStatus.COMPLETED);
        assertThat(parent.notifications()).isEmpty();
    }

    @Test
    void everyTerminalStatusTellsTheParent() {
        running("parent", null);
        submitted("completed", "parent");
        submitted("failed", "parent");
        submitted("cancelled", "parent");

        store.suspend("parent", TaskOutcome.suspendUntilNotified());
        assertThat(store.finish(claim("completed").completed("done")))
                .extracting(TaskRecord::id).containsExactly("parent");
        claim("parent");
        assertThat(store.drainNotifications("parent")).extracting(TaskNotification::fromTaskId)
                .containsExactly("completed");

        store.suspend("parent", TaskOutcome.suspendUntilNotified());
        assertThat(store.finish(claim("failed").failed(TaskFailure.of("broken", 1))))
                .extracting(TaskRecord::id).containsExactly("parent");
        claim("parent");
        assertThat(store.drainNotifications("parent")).extracting(TaskNotification::fromTaskId)
                .containsExactly("failed");

        store.suspend("parent", TaskOutcome.suspendUntilNotified());
        // Cancelled while queued: the cancel writes the status, the queue then finishes the record.
        assertThat(store.finish(store.requestCancel("cancelled").orElseThrow()))
                .extracting(TaskRecord::id).containsExactly("parent");
        claim("parent");
        assertThat(store.drainNotifications("parent"))
                .singleElement()
                .satisfies(mail -> {
                    assertThat(mail.tellsChildEnded()).isTrue();
                    assertThat(mail.fromTaskId()).isEqualTo("cancelled");
                });
    }

    @Test
    void aQueueRunsTheParentOncePerEndedChild() throws Exception {
        try (LocalTaskQueue queue = new LocalTaskQueue(store)) {
            CountDownLatch releaseA = new CountDownLatch(1);
            CountDownLatch releaseB = new CountDownLatch(1);
            queue.register("child", ctx -> {
                ("a".equals(ctx.task().payload().get("name")) ? releaseA : releaseB).await();
                return TaskOutcome.done("done");
            });
            // Per round of the parent: who ended, and what it still waits for.
            List<List<String>> ended = new CopyOnWriteArrayList<>();
            List<Integer> open = new CopyOnWriteArrayList<>();
            queue.register("parent", ctx -> {
                if (!ctx.isResumed()) {
                    ctx.submitChild("child", Map.of("name", "a"));
                    ctx.submitChild("child", Map.of("name", "b"));
                    return TaskOutcome.suspendUntilChildren();
                }
                ended.add(ctx.notifications().stream().filter(TaskNotification::tellsChildEnded)
                        .map(mail -> (String) queue.get(mail.fromTaskId()).orElseThrow().payload().get("name"))
                        .toList());
                open.add(ctx.task().waitingFor().size());
                return ctx.task().waitingFor().isEmpty()
                        ? TaskOutcome.done("done") : TaskOutcome.suspendUntilChildren();
            });
            List<String> woken = new CopyOnWriteArrayList<>();
            queue.addListener(new TaskListener() {
                @Override public void onWoken(TaskRecord task) {
                    if (task.type().equals("parent")) woken.add(task.id());
                }
            });

            String parentId = queue.submit(TaskSubmission.of("parent", Map.of()));
            waitFor(() -> parked(queue, parentId, 2));
            releaseA.countDown();
            waitFor(() -> parked(queue, parentId, 1));
            releaseB.countDown();
            TaskRecord done = queue.await(parentId, Duration.ofSeconds(5));

            assertThat(done.status()).isEqualTo(TaskStatus.COMPLETED);
            // One round and one announcement per ended child — the last one included, which wakes the
            // parent both as the task it waited for and as mail.
            assertThat(ended).containsExactly(List.of("a"), List.of("b"));
            assertThat(open).containsExactly(1, 0);
            assertThat(woken).containsExactly(parentId, parentId);
        }
    }

    @Test
    void aCancelCascadeTellsTheParentOfTheCancelledTask() throws Exception {
        try (LocalTaskQueue queue = new LocalTaskQueue(store)) {
            queue.register("leaf", ctx -> TaskOutcome.suspendUntilNotified());
            queue.register("middle", ctx -> {
                ctx.submitChild("leaf", Map.of());
                return TaskOutcome.suspendUntilChildren();
            });
            List<TaskNotification> delivered = new CopyOnWriteArrayList<>();
            queue.register("top", ctx -> {
                if (!ctx.isResumed()) {
                    ctx.submitChild(TaskSubmission.of("middle", Map.of()).withId("middle"));
                    return TaskOutcome.suspendUntilNotified();
                }
                delivered.addAll(ctx.notifications());
                return TaskOutcome.done("done");
            });

            String topId = queue.submit(TaskSubmission.of("top", Map.of()));
            waitFor(() -> queue.children("middle").stream().anyMatch(leaf -> leaf.status() == TaskStatus.SUSPENDED)
                    && parked(queue, "middle", 1) && parked(queue, topId, 0));
            queue.cancel("middle");
            TaskRecord done = queue.await(topId, Duration.ofSeconds(5));

            assertThat(done.status()).isEqualTo(TaskStatus.COMPLETED);
            assertThat(delivered).singleElement().satisfies(mail -> {
                assertThat(mail.tellsChildEnded()).isTrue();
                assertThat(mail.fromTaskId()).isEqualTo("middle");
            });
            // The leaf's own end found its parent cancelled already: nothing was left there.
            assertThat(queue.children("middle")).allMatch(leaf -> leaf.status() == TaskStatus.CANCELLED);
            assertThat(queue.get("middle").orElseThrow().notifications()).isEmpty();
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** A queued task of a type of its own, so that {@link #claim} takes exactly this one. */
    private void submitted(String id, String parentId) {
        TaskSubmission submission = TaskSubmission.of(id, Map.of()).withId(id);
        store.insertIfAbsent(TaskRecord.queued(id, parentId == null ? submission : submission.withParent(parentId)));
    }

    private void running(String id, String parentId) {
        submitted(id, parentId);
        claim(id);
    }

    private TaskRecord claim(String id) {
        return store.claimNext(Set.of(id)).orElseThrow();
    }

    private static boolean parked(LocalTaskQueue queue, String id, int waitingFor) {
        return queue.get(id)
                .filter(task -> task.status() == TaskStatus.SUSPENDED && task.waitingFor().size() == waitingFor)
                .isPresent();
    }

    private static void waitFor(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("condition not met within 5s");
    }
}

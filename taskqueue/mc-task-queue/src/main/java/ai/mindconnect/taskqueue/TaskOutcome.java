package ai.mindconnect.taskqueue;

import java.util.Set;

/**
 * What a worker execution produced.
 *
 * <p>{@link Suspend} is the continuation mechanic: the worker returns instead of
 * blocking, its task occupies no thread and no worker slot until it is woken, and
 * the next execution finds its {@link TaskContext#state()} where it left it.
 * Because nobody blocks, bounded worker pools cannot deadlock on parent/child
 * chains, and a suspended task survives restarts and can resume on another node.
 */
public sealed interface TaskOutcome {

    record Completed(String result) implements TaskOutcome { }

    /**
     * Park until the awaited tasks are all terminal (COMPLETED, FAILED or
     * CANCELLED) — or until a {@link TaskNotification} arrives: a message
     * always wakes. The queue itself sends one to the parent of every task
     * that ends ({@link TaskNotification#childEnded}), so a parent is woken by
     * each child, not only by the last: woken does not mean all are done —
     * read {@link TaskContext#children()} and park again while some still run.
     * Save your continuation cursor via {@link TaskContext#updateState}
     * BEFORE returning this.
     */
    record Suspend(Set<String> awaitedTaskIds, boolean awaitChildren) implements TaskOutcome {

        /** Waits for mail alone; not the same as an empty wait on children, which requeues. */
        public boolean notificationOnly() {
            return awaitedTaskIds.isEmpty() && !awaitChildren;
        }
    }

    static TaskOutcome done(String result) {
        return new Completed(result);
    }

    static Suspend suspendUntil(String... taskIds) {
        return new Suspend(Set.of(taskIds), false);
    }

    static Suspend suspendUntil(Set<String> taskIds) {
        return new Suspend(Set.copyOf(taskIds), false);
    }

    /**
     * Park until every sub-task of this task is terminal — the usual fan-out,
     * without naming a single id. The queue resolves the children at the
     * moment of suspending, so one submitted a heartbeat earlier still counts,
     * and a task with no children at all is simply requeued. Each child that
     * ends wakes the parent (see {@link Suspend}); returning this again parks
     * it on the ones still running.
     */
    static Suspend suspendUntilChildren() {
        return new Suspend(Set.of(), true);
    }

    /**
     * Park until someone sends a {@link TaskNotification} — no awaited set at
     * all. For tasks woken by the outside world (a webhook, an operator) or by
     * a sibling rather than by a child finishing.
     */
    static Suspend suspendUntilNotified() {
        return new Suspend(Set.of(), false);
    }
}

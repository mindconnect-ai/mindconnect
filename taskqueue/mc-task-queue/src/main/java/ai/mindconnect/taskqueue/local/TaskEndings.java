package ai.mindconnect.taskqueue.local;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The steps under way in this process that may end a task. An end is stored before the listeners
 * have heard it; a step begins before its first write to the store and closes after the telling, so
 * nobody finds a task ended whose end is neither told nor noted here.
 */
final class TaskEndings {

    private final Set<Ending> underWay = ConcurrentHashMap.newKeySet();

    /** One step, made by the thread that began it. */
    final class Ending implements AutoCloseable {
        private final String taskId;
        private final Thread thread = Thread.currentThread();
        private final CompletableFuture<Void> told = new CompletableFuture<>();

        private Ending(String taskId) {
            this.taskId = taskId;
        }

        @Override
        public void close() {
            underWay.remove(this);
            told.complete(null);
        }
    }

    Ending begin(String taskId) {
        Ending ending = new Ending(taskId);
        underWay.add(ending);
        return ending;
    }

    /** Waits until the end of an ended task is told; a listener that is being told it does not wait for itself. */
    void awaitTold(String taskId, long deadlineNanos) throws InterruptedException, ExecutionException, TimeoutException {
        for (Ending ending : underWay) {
            if (ending.taskId.equals(taskId) && ending.thread != Thread.currentThread()) {
                ending.told.get(deadlineNanos - System.nanoTime(), TimeUnit.NANOSECONDS);
            }
        }
    }
}

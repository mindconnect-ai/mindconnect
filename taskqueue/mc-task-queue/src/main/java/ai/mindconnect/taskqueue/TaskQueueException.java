package ai.mindconnect.taskqueue;

/** Queue-level failure: await timeout, unknown id, queue closed; what the store failed on is the cause. */
public class TaskQueueException extends RuntimeException {

    /** {@code cause} may be {@code null}; {@link #of(String)} says so in fewer words. */
    public TaskQueueException(String message, Throwable cause) {
        super(message, cause);
    }

    /** A failure of the queue itself, with nothing beneath it. */
    public static TaskQueueException of(String message) {
        return new TaskQueueException(message, null);
    }
}

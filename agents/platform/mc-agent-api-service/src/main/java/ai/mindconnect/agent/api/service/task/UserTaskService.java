package ai.mindconnect.agent.api.service.task;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.taskqueue.service.SessionTask;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * The work the task queue does for the caller: their turns and the tool calls of those turns, read,
 * followed and cancelled. A task is the caller's when it was submitted by them in the namespace they
 * are in — the queue serves every namespace, so nothing else may show.
 */
public final class UserTaskService {

    private static final int QUERY_LIMIT = 1000;

    private static final List<TaskStatus> ACTIVE = List.of(TaskStatus.RUNNING, TaskStatus.SUSPENDED, TaskStatus.QUEUED);

    private static final List<TaskStatus> ENDED = List.of(TaskStatus.COMPLETED, TaskStatus.FAILED, TaskStatus.CANCELLED);

    private final ManagementRuntime runtime;
    private final TaskQueue queue;
    private final TaskTransitionChannel transitionChannel = new TaskTransitionChannel();

    public UserTaskService(ManagementRuntime runtime) {
        this.runtime = runtime;
        this.queue = runtime.get(TaskQueue.class);
        queue.addListener(transitionChannel);
    }

    /** The caller's tasks, oldest first: those under way, and with {@code activeOnly} off the ended ones the queue still keeps. */
    public List<TaskView> getTasks(boolean activeOnly) {
        Predicate<TaskRecord> own = ownedBy(runtime.scope());
        return (activeOnly ? ACTIVE.stream() : Stream.concat(ACTIVE.stream(), ENDED.stream()))
                .flatMap(status -> queue.byStatus(status, QUERY_LIMIT).stream())
                .filter(own)
                .sorted(Comparator.comparing(TaskRecord::submittedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(TaskView::of)
                .toList();
    }

    public TaskView getTask(String taskId) {
        return TaskView.of(own(taskId));
    }

    /** Asks a task under way to stop; an ended one stays as it is. The task as it stands afterwards. */
    public TaskView cancel(String taskId) {
        if (!own(taskId).status().terminal()) queue.cancel(taskId);
        return TaskView.of(own(taskId));
    }

    /** What happens to the caller's tasks from now on, until the subscription is closed. */
    public Subscription follow(Consumer<TaskEvent> follower) {
        return transitionChannel.follow(ownedBy(runtime.scope()), follower);
    }

    private TaskRecord own(String taskId) {
        return queue.get(taskId).filter(ownedBy(runtime.scope()))
                .orElseThrow(() -> new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such task"));
    }

    private static Predicate<TaskRecord> ownedBy(Scope caller) {
        String user = caller.userIfAny().map(known -> known.value()).orElse(null);
        String namespace = caller.namespace().value();
        return task -> SessionTask.of(task)
                .filter(known -> user != null && user.equals(known.user()) && namespace.equals(known.namespace()))
                .isPresent();
    }
}

package ai.mindconnect.agent.api.service.task;

import java.util.function.Consumer;
import java.util.function.Predicate;

import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * The queue's transitions handed on to whoever follows them. A listener of the queue runs on the
 * thread of the transition and must not hold it up, so each callback only publishes; every follower
 * reads from a queue of its own.
 */
final class TaskTransitionChannel implements TaskListener {

    record Transition(String type, TaskRecord task) {
    }

    private final Channel<Transition> channel = new ChannelRegistry().channel("task-transitions");

    /** What happens to the tasks {@code selected} picks, from now on. */
    Subscription follow(Predicate<TaskRecord> selected, Consumer<TaskEvent> follower) {
        return channel.subscribe(channel.lastSeq(), transition -> selected.test(transition.task()),
                event -> follower.accept(TaskEvent.of(event.value().type(), event.value().task())));
    }

    @Override
    public void onSubmitted(TaskRecord task) {
        channel.publish(new Transition("task_submitted", task));
    }

    @Override
    public void onStarted(TaskRecord task) {
        channel.publish(new Transition("task_started", task));
    }

    @Override
    public void onSuspended(TaskRecord task) {
        channel.publish(new Transition("task_suspended", task));
    }

    @Override
    public void onWoken(TaskRecord task) {
        channel.publish(new Transition("task_woken", task));
    }

    @Override
    public void onStateChanged(TaskRecord task) {
        channel.publish(new Transition("task_state_changed", task));
    }

    @Override
    public void onTerminal(TaskRecord task) {
        channel.publish(new Transition("task_terminal", task));
    }
}

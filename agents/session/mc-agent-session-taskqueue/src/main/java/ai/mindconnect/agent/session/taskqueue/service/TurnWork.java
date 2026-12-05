package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;

import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskWorker;

/**
 * The turn service with everything that works for it on the queue, built together because they
 * share their parts. Building it touches nothing: the queue learns of it in {@link #begin}.
 */
final class TurnWork {

    private final TaskQueue queue;
    private final DefaultTurnService turnService;
    private final TurnQueueing queueing;
    private final SessionTurnCleanup cleanup;
    private final List<TaskListener> listeners;
    private final Map<String, TaskWorker> workers;

    /**
     * @param listeners hear the queue's tasks, in this order
     * @param workers   run the queue's tasks, by the type each runs
     */
    TurnWork(TaskQueue queue, DefaultTurnService turnService, TurnQueueing queueing, SessionTurnCleanup cleanup,
             List<TaskListener> listeners, Map<String, TaskWorker> workers) {
        this.queue = queue;
        this.turnService = turnService;
        this.queueing = queueing;
        this.cleanup = cleanup;
        this.listeners = List.copyOf(listeners);
        this.workers = Map.copyOf(workers);
    }

    DefaultTurnService turnService() {
        return turnService;
    }

    TurnTaskMapper turnTaskMapper() {
        return queueing.turnTaskMapper();
    }

    SessionTurnCleanup cleanup() {
        return cleanup;
    }

    /**
     * Puts the listeners on the queue and, where this runtime runs its work, the workers: from here on
     * turns run. Calls an earlier process left with their answer are woken first.
     */
    void begin(boolean runWorkers) {
        listeners.forEach(queue::addListener);
        if (runWorkers) {
            queueing.answerDispatcher().wakeAnswered();
            workers.forEach(queue::register);
        }
    }
}

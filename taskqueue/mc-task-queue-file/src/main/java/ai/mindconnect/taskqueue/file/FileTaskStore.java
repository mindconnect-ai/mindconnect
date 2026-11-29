package ai.mindconnect.taskqueue.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskFailure;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tasks on files, for one process: every task a JSON file {@code <id>.json} in the directory,
 * so that a task waiting for an answer, queued or suspended is still there after a restart.
 *
 * <p>The transitions are the in-memory store's — this store holds one, runs every operation on it
 * under its own monitor and then writes what the operation changed: the records that differ from
 * what is on disk, and deletes the ones that went. One semantics for both stores, and the file
 * store adds nothing but durability.
 *
 * <p>A transition that changes several records — a child finishing wakes its parent — is written
 * file by file; a crash between the two leaves the parent waiting for a child that is done. Opening
 * mends that: every finished task that a loaded one still waits for is finished again, which wakes
 * the waiter. A task that was RUNNING when the process died is found RUNNING and failed by the
 * queue's startup sweep, as on every store without leases.
 *
 * <p>One process per directory (see {@link JsonDirectory}); a cluster needs the JDBC store.
 */
public final class FileTaskStore implements TaskStore, AutoCloseable {

    private final InMemoryTaskStore tasks = new InMemoryTaskStore();
    private final JsonDirectory files;
    /** What is on disk, by id: the picture the next write is compared with. */
    private final Map<String, TaskRecord> written = new HashMap<>();

    /** Opens {@code directory}, creating it if needed, and reads the tasks a previous run left there. */
    public FileTaskStore(Path directory, JsonMapperFactory json) {
        this.files = new JsonDirectory(directory, json);
        List<TaskRecord> stored = files.readAll(TaskRecord.class).stream()
                // The in-memory store's insertion order is the FIFO tie-breaker: submitted first, first in.
                .sorted(Comparator.comparing(TaskRecord::submittedAt).thenComparing(TaskRecord::id))
                .toList();
        stored.forEach(record -> {
            tasks.insertIfAbsent(record);
            written.put(record.id(), record);
        });
        synchronized (this) {
            for (TaskRecord record : stored) {
                boolean awaited = stored.stream().anyMatch(other -> other.waitingFor().contains(record.id()));
                if (record.status().terminal() && awaited) {
                    tasks.finish(record);
                }
            }
            persist();
        }
    }

    @Override
    public synchronized void save(TaskRecord record) {
        tasks.save(record);
        persist();
    }

    @Override
    public synchronized Optional<TaskRecord> insertIfAbsent(TaskRecord record) {
        Optional<TaskRecord> existing = tasks.insertIfAbsent(record);
        persist();
        return existing;
    }

    @Override
    public synchronized Optional<TaskRecord> find(String id) {
        return tasks.find(id);
    }

    @Override
    public synchronized List<TaskRecord> byStatus(TaskStatus status, int limit) {
        return tasks.byStatus(status, limit);
    }

    @Override
    public synchronized Optional<TaskRecord> claimNext(Set<String> types) {
        Optional<TaskRecord> claimed = tasks.claimNext(types);
        persist();
        return claimed;
    }

    @Override
    public synchronized Optional<TaskRecord> requestCancel(String id) {
        Optional<TaskRecord> cancelled = tasks.requestCancel(id);
        persist();
        return cancelled;
    }

    @Override
    public synchronized TaskRecord suspend(String id, TaskOutcome.Suspend suspend) {
        TaskRecord suspended = tasks.suspend(id, suspend);
        persist();
        return suspended;
    }

    @Override
    public synchronized Optional<TaskRecord> notify(String id, TaskNotification notification) {
        Optional<TaskRecord> woken = tasks.notify(id, notification);
        persist();
        return woken;
    }

    @Override
    public synchronized List<TaskNotification> drainNotifications(String id) {
        List<TaskNotification> drained = tasks.drainNotifications(id);
        persist();
        return drained;
    }

    @Override
    public synchronized List<TaskRecord> finish(TaskRecord terminal) {
        List<TaskRecord> woken = tasks.finish(terminal);
        persist();
        return woken;
    }

    @Override
    public synchronized void updateState(String id, Map<String, Object> state) {
        tasks.updateState(id, state);
        persist();
    }

    @Override
    public synchronized List<TaskRecord> byParent(String id) {
        return tasks.byParent(id);
    }

    @Override
    public synchronized List<TaskRecord> sweepRunning(String reason) {
        List<TaskRecord> swept = tasks.sweepRunning(reason);
        persist();
        return swept;
    }

    @Override
    public synchronized TaskRecord retry(String id, Duration delay, TaskFailure failure) {
        TaskRecord retried = tasks.retry(id, delay, failure);
        persist();
        return retried;
    }

    @Override
    public synchronized int purgeTerminal(Instant before) {
        int purged = tasks.purgeTerminal(before);
        persist();
        return purged;
    }

    @Override
    public synchronized Optional<Instant> nextDueAt(Set<String> types) {
        return tasks.nextDueAt(types);
    }

    /** Releases the directory; the store is not to be used afterwards. */
    @Override
    public synchronized void close() {
        files.close();
    }

    /** Writes what changed since the last write and deletes what went; called under the monitor. */
    private void persist() {
        Map<String, TaskRecord> now = new HashMap<>();
        for (TaskStatus status : TaskStatus.values()) {
            tasks.byStatus(status, Integer.MAX_VALUE).forEach(record -> now.put(record.id(), record));
        }
        for (TaskRecord record : now.values()) {
            if (!record.equals(written.get(record.id()))) {
                files.write(record.id(), record);
                written.put(record.id(), record);
            }
        }
        for (String id : List.copyOf(written.keySet())) {
            if (!now.containsKey(id)) {
                files.delete(id);
                written.remove(id);
            }
        }
    }
}

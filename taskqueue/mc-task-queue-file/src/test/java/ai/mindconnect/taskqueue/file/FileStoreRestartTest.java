package ai.mindconnect.taskqueue.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueueException;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.Instant;

/** What only a store on files has to show: its tasks and shared state outlive the process. */
class FileStoreRestartTest {

    private static final JsonMapperFactory JSON = new JsonMapperFactory(List.of());

    @TempDir
    Path directory;

    @Test
    void a_suspended_task_and_its_state_are_there_after_reopening_and_the_next_queue_resumes_it() throws Exception {
        String id;
        try (FileTaskStore store = new FileTaskStore(directory, JSON); LocalTaskQueue queue = new LocalTaskQueue(store)) {
            queue.register("approval", context -> context.isResumed()
                    ? TaskOutcome.done("approved with " + context.task().payload().get("note"))
                    : TaskOutcome.suspendUntilNotified());
            id = queue.submit(TaskSubmission.of("approval", Map.of("note", "ok", "count", 3)));
            waitFor(store, id, TaskStatus.SUSPENDED);
        }

        try (FileTaskStore store = new FileTaskStore(directory, JSON); LocalTaskQueue queue = new LocalTaskQueue(store)) {
            TaskRecord reopened = store.find(id).orElseThrow();
            assertThat(reopened.status()).isEqualTo(TaskStatus.SUSPENDED);
            assertThat(reopened.payload()).containsEntry("note", "ok").containsEntry("count", 3);

            queue.register("approval", context -> context.isResumed()
                    ? TaskOutcome.done("approved with " + context.task().payload().get("note"))
                    : TaskOutcome.suspendUntilNotified());
            queue.notify(id, TaskNotification.from("user"));
            assertThat(queue.await(id, Duration.ofSeconds(5)).result()).isEqualTo("approved with ok");
        }
    }

    @Test
    void a_task_running_when_the_process_died_is_failed_by_the_next_queue() {
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            store.insertIfAbsent(TaskRecord.queued("task-1", TaskSubmission.of("job", Map.of())));
            store.claimNext(Set.of("job"));        // RUNNING on disk, and the process "dies" here
        }

        try (FileTaskStore store = new FileTaskStore(directory, JSON); LocalTaskQueue queue = new LocalTaskQueue(store)) {
            TaskRecord swept = store.find("task-1").orElseThrow();
            assertThat(swept.status()).isEqualTo(TaskStatus.FAILED);
            assertThat(swept.failure().message()).isEqualTo("interrupted by restart");
        }
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            assertThat(store.find("task-1").orElseThrow().status()).isEqualTo(TaskStatus.FAILED);
        }
    }

    @Test
    void a_parent_whose_wake_was_lost_between_two_files_is_woken_on_opening() {
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            store.insertIfAbsent(TaskRecord.queued("parent", TaskSubmission.of("job", Map.of())));
            store.claimNext(Set.of("job"));
            store.insertIfAbsent(TaskRecord.queued("child", TaskSubmission.of("job", Map.of()).withParent("parent")));
            store.suspend("parent", TaskOutcome.suspendUntil("child"));
            store.save(store.find("child").orElseThrow().completed("done"));   // written without waking the parent
            assertThat(store.find("parent").orElseThrow().status()).isEqualTo(TaskStatus.SUSPENDED);
        }

        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            TaskRecord parent = store.find("parent").orElseThrow();
            assertThat(parent.status()).isEqualTo(TaskStatus.QUEUED);
            assertThat(parent.waitingFor()).isEmpty();
        }
    }

    @Test
    void the_temporary_file_of_a_write_cut_short_is_skipped_and_the_previous_version_read() throws Exception {
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            store.insertIfAbsent(TaskRecord.queued("task-1", TaskSubmission.of("job", Map.of())));
        }
        Files.writeString(directory.resolve(".task-1.json.123.tmp"), "{\"id\": \"task-1\", \"sta");

        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            assertThat(store.find("task-1").orElseThrow().status()).isEqualTo(TaskStatus.QUEUED);
            assertThat(store.byStatus(TaskStatus.QUEUED, 10)).hasSize(1);
        }
    }

    @Test
    void a_purged_task_leaves_no_file_behind() {
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            store.insertIfAbsent(TaskRecord.queued("task-1", TaskSubmission.of("job", Map.of())));
            store.finish(store.claimNext(Set.of("job")).orElseThrow().completed("done"));
            assertThat(store.purgeTerminal(Instant.now().plusSeconds(1))).isEqualTo(1);
        }
        assertThat(directory.resolve(JsonDirectory.fileName("task-1"))).doesNotExist();
        try (FileTaskStore store = new FileTaskStore(directory, JSON)) {
            assertThat(store.find("task-1")).isEmpty();
        }
    }

    @Test
    void a_second_store_on_the_same_directory_is_refused_until_the_first_lets_go() {
        FileTaskStore first = new FileTaskStore(directory, JSON);

        assertThatThrownBy(() -> new FileTaskStore(directory, JSON))
                .isInstanceOf(TaskQueueException.class)
                .hasMessageContaining("is in use");
        first.close();
        new FileTaskStore(directory, JSON).close();
    }

    @Test
    void shared_state_is_there_after_reopening_and_a_cleared_id_is_gone() {
        try (FileSharedStateStore shared = new FileSharedStateStore(directory, JSON)) {
            shared.putIfAbsent("session-turns:default:s-1", "after:first", "turn-1");
            shared.put("session-turns:default:s-1", "last", "turn-1");
            shared.put("crawl-1", "https://a", true);
            shared.clear("crawl-1");
        }

        try (FileSharedStateStore shared = new FileSharedStateStore(directory, JSON)) {
            assertThat(shared.all("session-turns:default:s-1"))
                    .containsEntry("after:first", "turn-1").containsEntry("last", "turn-1");
            assertThat(shared.putIfAbsent("session-turns:default:s-1", "after:first", "turn-2")).isFalse();
            assertThat(shared.all("crawl-1")).isEmpty();
        }
    }

    @Test
    void ids_that_differ_only_in_case_or_carry_a_path_stay_apart() {
        assertThat(JsonDirectory.fileName("Turn-1")).isNotEqualTo(JsonDirectory.fileName("turn-1"));
        assertThat(JsonDirectory.fileName("../etc/passwd")).doesNotContain("/").doesNotStartWith(".");
        assertThat(JsonDirectory.fileName("task_0a-9")).isEqualTo("task_0a-9.json");
    }

    private static void waitFor(FileTaskStore store, String id, TaskStatus status) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (store.find(id).orElseThrow().status() != status) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError(id + " never became " + status);
            }
            Thread.sleep(10);
        }
    }
}

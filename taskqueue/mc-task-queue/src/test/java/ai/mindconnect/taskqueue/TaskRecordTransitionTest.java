package ai.mindconnect.taskqueue;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TaskRecordTransitionTest {

    private static TaskRecord queued(String id) {
        return TaskRecord.queued(id, TaskSubmission.of("t", Map.of()));
    }

    @Test
    void a_cancel_flags_a_running_task_and_cancels_any_other_outright() {
        TaskRecord running = queued("a").claimed("node").cancelRequestedNow();
        TaskRecord waiting = queued("b").cancelRequestedNow();

        assertThat(running.status()).isEqualTo(TaskStatus.RUNNING);
        assertThat(running.cancelRequested()).isTrue();
        assertThat(waiting.status()).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void a_message_wakes_a_suspended_task_but_leaves_a_running_one_running() {
        TaskNotification note = TaskNotification.from("x");

        TaskRecord suspended = queued("a").claimed("node").suspended(Set.of("c")).notified(note);
        TaskRecord running = queued("b").claimed("node").notified(note);

        assertThat(suspended.status()).isEqualTo(TaskStatus.QUEUED);
        assertThat(suspended.waitingFor()).containsExactly("c");
        assertThat(running.status()).isEqualTo(TaskStatus.RUNNING);
        assertThat(running.notifications()).containsExactly(note);
    }

    @Test
    void the_last_awaited_task_requeues_a_suspended_task_but_only_updates_the_ledger_of_a_running_one() {
        TaskRecord suspended = queued("a").claimed("node").suspended(Set.of("c")).notWaitingFor("c");
        TaskRecord running = queued("b").claimed("node").withWaitingFor(Set.of("c")).notWaitingFor("c");

        assertThat(suspended.status()).isEqualTo(TaskStatus.QUEUED);
        assertThat(running.status()).isEqualTo(TaskStatus.RUNNING);
        assertThat(running.waitingFor()).isEmpty();
    }

    @Test
    void only_a_tree_finished_and_old_as_a_whole_is_purgeable() {
        Instant later = Instant.now().plusSeconds(60);
        TaskRecord doneRoot = queued("root").completed("ok");
        TaskRecord doneChild = TaskRecord.queued("child",
                TaskSubmission.of("t", Map.of()).withParent("root")).completed("ok");
        TaskRecord openRoot = queued("open");
        TaskRecord orphan = TaskRecord.queued("orphan",
                TaskSubmission.of("t", Map.of()).withParent("gone")).failed(TaskFailure.of("x", 1));

        List<String> purgeable = TaskTrees.purgeable(List.of(doneRoot, doneChild, openRoot, orphan), later);

        assertThat(purgeable).containsExactlyInAnyOrder("root", "child", "orphan");
    }
}

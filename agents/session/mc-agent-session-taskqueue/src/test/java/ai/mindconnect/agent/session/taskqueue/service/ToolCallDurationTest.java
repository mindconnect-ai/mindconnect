package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import org.junit.jupiter.api.Test;

/**
 * A tool card drawn from the history said "(0 ms)" for every call, however long it ran: the
 * result kept no duration. It keeps how long the call's task took.
 */
class ToolCallDurationTest {

    private static final Instant SUBMITTED = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void a_call_takes_from_its_tasks_submission_to_its_end() {
        TaskRecord ran = task(SUBMITTED, SUBMITTED.plusMillis(100), SUBMITTED.plusMillis(2522));

        assertThat(QueuedToolExecutor.durationOf(ran)).isEqualTo(2522);
    }

    @Test
    void a_call_whose_task_was_claimed_anew_counts_the_wait_in_between() {
        // A run_agent call is suspended while its sub-agent works and claimed again for the result.
        TaskRecord resumed = task(SUBMITTED, SUBMITTED.plusSeconds(9), SUBMITTED.plusSeconds(9).plusMillis(5));

        assertThat(QueuedToolExecutor.durationOf(resumed)).isEqualTo(9005);
    }

    @Test
    void a_task_that_does_not_tell_its_times_counts_nothing() {
        assertThat(QueuedToolExecutor.durationOf(task(SUBMITTED, null, null))).isZero();
    }

    private static TaskRecord task(Instant submitted, Instant started, Instant ended) {
        return new TaskRecord("t1", "tool-call", TaskStatus.COMPLETED, Map.of(), 0, null, 1, null, false,
                Set.of(), List.of(), false, Map.of(), "ok", null, null, 1, submitted, started, ended);
    }
}

package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * How long a call ran is one rule for the result a call writes itself and the one it is closed
 * with: from when its task last began to run, its sub-agents' work included, the time somebody
 * took to answer left out.
 */
class ToolCallDurationTest {

    private static final Instant BEGAN = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void a_call_that_finished_ran_from_when_its_task_began_to_run() {
        assertThat(ToolCallWorker.ran(BEGAN, Map.of(), BEGAN.plusMillis(2522))).contains(Duration.ofMillis(2522));
    }

    @Test
    void a_call_that_asked_first_ran_from_when_its_task_began_anew_with_the_answer() {
        // The task parked with its question at 10:00:00 and was woken with the answer a minute later.
        Instant wokenWithTheAnswer = BEGAN.plusSeconds(60);

        assertThat(ToolCallWorker.ran(wokenWithTheAnswer, Map.of(), wokenWithTheAnswer.plusMillis(300)))
                .contains(Duration.ofMillis(300));
    }

    @Test
    void a_call_handed_to_sub_agents_ran_from_when_it_was_handed_on_however_often_its_task_began_since() {
        Instant wokenForTheirAnswers = BEGAN.plusSeconds(9);

        assertThat(ToolCallWorker.ran(wokenForTheirAnswers, Map.of(ToolCallWorker.RAN_SINCE, BEGAN.toString()),
                wokenForTheirAnswers.plusMillis(5))).contains(Duration.ofMillis(9005));
    }

    @Test
    void a_call_stopped_while_it_ran_ran_until_its_task_ended() {
        Instant stopped = BEGAN.plusMillis(1018);

        assertThat(ToolCallWorker.ran(BEGAN, Map.of(), stopped)).contains(Duration.ofMillis(1018));
    }

    @Test
    void a_call_stopped_while_it_waited_for_an_answer_did_not_run() {
        assertThat(ToolCallWorker.ran(BEGAN, Map.of(ToolCallWorker.ASKS, true), BEGAN.plusSeconds(60))).isEmpty();
    }

    @Test
    void a_call_whose_task_never_began_did_not_run() {
        assertThat(ToolCallWorker.ran(null, Map.of(), BEGAN)).isEmpty();
    }
}

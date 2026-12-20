package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;

class TurnEndNoticeTest {

    private static Turn turn(TurnStatus status, TurnOutcome outcome) {
        return new Turn(TurnId.random(), Optional.empty(), SessionId.random(), AgentDefinition.of("planner", "any"),
                status, List.of(), Optional.ofNullable(outcome), Optional.empty());
    }

    private static Turn answered(TurnMessage answer) {
        return turn(TurnStatus.COMPLETED, TurnOutcome.completed(Usage.ZERO, 1, answer));
    }

    @Test
    void a_turn_that_answered_within_its_limits_has_no_notice() {
        assertThat(TurnEndNotice.of(answered(TurnMessage.assistant("Done.")))).isEmpty();
    }

    @Test
    void a_turn_that_used_up_its_rounds_still_calling_tools_says_so_and_how_to_go_on() {
        Turn turn = turn(TurnStatus.INCOMPLETE,
                TurnOutcome.incomplete(TurnOutcome.IncompleteReason.MAX_ROUNDS, Usage.ZERO, 41));

        assertThat(TurnEndNotice.of(turn)).hasValueSatisfying(notice ->
                assertThat(notice).contains("used up its tool rounds").contains("\"continue\""));
    }

    @Test
    void a_turn_cut_off_at_the_output_limit_says_so() {
        Turn turn = turn(TurnStatus.INCOMPLETE,
                TurnOutcome.incomplete(TurnOutcome.IncompleteReason.MAX_OUTPUT_TOKENS, Usage.ZERO, 1));

        assertThat(TurnEndNotice.of(turn)).hasValueSatisfying(notice -> assertThat(notice).contains("output limit"));
    }

    @Test
    void an_answer_given_at_the_round_cap_is_marked_as_possibly_unfinished() {
        assertThat(TurnEndNotice.of(answered(TurnMessage.assistant("So far.").atRoundCap(40))))
                .hasValueSatisfying(notice -> assertThat(notice).contains("limit of 40 tool rounds"));
    }

    @Test
    void a_turn_the_model_ended_without_text_says_so() {
        assertThat(TurnEndNotice.of(answered(TurnMessage.assistant(""))))
                .hasValue("The agent ended the turn without saying anything.");
    }

    @Test
    void a_turn_that_failed_was_cancelled_or_waits_has_no_notice_of_its_own() {
        assertThat(TurnEndNotice.of(turn(TurnStatus.FAILED, null))).isEmpty();
        assertThat(TurnEndNotice.of(turn(TurnStatus.CANCELLED, null))).isEmpty();
        assertThat(TurnEndNotice.of(turn(TurnStatus.INTERRUPTED, null))).isEmpty();
    }
}

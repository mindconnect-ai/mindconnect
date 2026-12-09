package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;

class TurnTest {

    @Test
    void a_turn_stands_still_when_it_is_over_or_waits_for_an_answer() {
        assertThat(turn(TurnStatus.QUEUED).standsStill()).isFalse();
        assertThat(turn(TurnStatus.RUNNING).standsStill()).isFalse();
        assertThat(turn(TurnStatus.WAITING).standsStill()).isFalse();
        assertThat(turn(TurnStatus.INTERRUPTED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.COMPLETED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.FAILED).standsStill()).isTrue();
        assertThat(turn(TurnStatus.CANCELLED).standsStill()).isTrue();
    }

    @Test
    void the_text_is_the_answer_of_a_completed_turn_and_empty_for_any_other() {
        Turn completed = new Turn(TurnId.of("t1"), Optional.empty(), SessionId.of("s1"),
                AgentDefinition.builder()
                        .name("helper")
                        .instructions("You help.")
                        .model("any")
                        .build(), TurnStatus.COMPLETED, List.of(),
                Optional.of(TurnOutcome.completed(Usage.ZERO, 1, TurnMessage.assistant("Hello."))), Optional.empty());

        assertThat(completed.text()).isEqualTo("Hello.");
        assertThat(turn(TurnStatus.RUNNING).text()).isEmpty();
        assertThat(turn(TurnStatus.FAILED).text()).isEmpty();
    }

    @Test
    void the_typed_answer_is_read_from_what_the_turns_final_message_carries() {
        TurnMessage answer = TurnMessage.assistant("{\"item\":\"desk\",\"count\":12}")
                .with(TurnHistory.STRUCTURED_ANSWER, Map.of("item", "desk", "count", 12));

        assertThat(completed(answer).answer(Stock.class)).isEqualTo(new Stock("desk", 12));
    }

    @Test
    void a_completed_turn_that_gave_no_typed_answer_fails_as_answer_not_given() {
        assertThatThrownBy(() -> completed(TurnMessage.assistant("Twelve desks.")).answer(Stock.class))
                .isInstanceOfSatisfying(TurnFailedException.class, failed -> {
                    assertThat(failed.failure().kind()).isEqualTo(TurnFailure.Kind.ANSWER_NOT_GIVEN);
                    assertThat(failed).hasMessageContaining("Twelve desks.");
                });
    }

    @Test
    void the_typed_answer_of_a_turn_without_an_answer_is_thrown_as_its_plain_answer_is() {
        assertThatThrownBy(() -> turn(TurnStatus.INTERRUPTED).answer(Stock.class))
                .isInstanceOf(TurnNotCompletedException.class);
        assertThatThrownBy(() -> turn(TurnStatus.CANCELLED).answer(Stock.class))
                .isInstanceOf(TurnNotCompletedException.class);
    }

    @Test
    void a_request_asked_for_a_typed_answer_keeps_its_input_and_metadata_and_carries_the_schema() {
        TurnRequest request = new TurnRequest(SessionId.of("s1"), List.of(ContentPart.text("How many desks?")),
                Map.of("source", "chat")).answerAs(Stock.class);

        assertThat(request.text()).isEqualTo("How many desks?");
        assertThat(request.metadata()).containsEntry("source", "chat").containsKey(TurnHistory.ANSWER_SCHEMA);
    }

    record Stock(String item, int count) { }

    private static Turn completed(TurnMessage answer) {
        return new Turn(TurnId.of("t1"), Optional.empty(), SessionId.of("s1"),
                AgentDefinition.builder()
                        .name("helper")
                        .instructions("You help.")
                        .model("any")
                        .build(), TurnStatus.COMPLETED, List.of(),
                Optional.of(TurnOutcome.completed(Usage.ZERO, 1, answer)), Optional.empty());
    }

    private static Turn turn(TurnStatus status) {
        return new Turn(TurnId.of("t1"), Optional.empty(), SessionId.of("s1"),
                AgentDefinition.builder()
                        .name("helper")
                        .instructions("You help.")
                        .model("any")
                        .build(), status, List.of(), Optional.empty(), Optional.empty());
    }
}

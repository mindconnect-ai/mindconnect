package ai.mindconnect.agent.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import org.junit.jupiter.api.Test;

/** An answer to what a tool call asks: what became of it comes back, an answer of the wrong kind is a conflict. */
class ConflictExceptionTest {

    @Test
    void an_answer_that_was_taken_or_reached_nothing_comes_back_as_it_was_delivered() {
        InterruptionAnswer approval = InterruptionAnswer.approve("c1");
        AnswerDelivery taken = new AnswerDelivery(List.of(TurnId.of("t1")), List.of());
        AnswerDelivery late = new AnswerDelivery(List.of(), List.of(new NotDelivered(approval, Reason.NOT_WAITING)));

        assertThat(ConflictException.requireRightKind(taken, approval)).isEqualTo(taken);
        assertThat(ConflictException.requireRightKind(late, approval)).isEqualTo(late);
    }

    @Test
    void an_answer_of_the_wrong_kind_is_a_conflict_that_names_what_the_call_asks_for() {
        InterruptionAnswer words = InterruptionAnswer.text("b1", "go ahead");
        AnswerDelivery refused = new AnswerDelivery(List.of(), List.of(new NotDelivered(words, Reason.WRONG_KIND)));

        assertThatThrownBy(() -> ConflictException.requireRightKind(refused, words))
                .isInstanceOfSatisfying(ConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo(ApiError.Code.WRONG_KIND))
                .hasMessage("Call b1 asks for a decision, not for a reply in words");
    }
}

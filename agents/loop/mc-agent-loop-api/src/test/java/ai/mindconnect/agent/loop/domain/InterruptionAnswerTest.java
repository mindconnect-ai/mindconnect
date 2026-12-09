package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

/**
 * An answer is made with the factories and read with typed readers; underneath it keeps the map a
 * parked turn stores and a client sends, with the keys it always had.
 */
class InterruptionAnswerTest {

    @Test
    void each_factory_writes_the_shape_that_is_stored() {
        assertThat(InterruptionAnswer.approve("c1").answer()).isEqualTo(Map.of("approved", true));
        assertThat(InterruptionAnswer.approveForSession("c1").answer())
                .isEqualTo(Map.of("approved", true, "remember", true));
        assertThat(InterruptionAnswer.reject("c1", "Not now.").answer())
                .isEqualTo(Map.of("approved", false, "text", "Not now."));
        assertThat(InterruptionAnswer.text("c1", "Bremen").answer()).isEqualTo(Map.of("text", "Bremen"));
    }

    @Test
    void the_readers_say_what_each_answer_means() {
        InterruptionAnswer approve = InterruptionAnswer.approve("c1");
        InterruptionAnswer always = InterruptionAnswer.approveForSession("c1");
        InterruptionAnswer reject = InterruptionAnswer.reject("c1", "Not now.");
        InterruptionAnswer reply = InterruptionAnswer.text("c1", "Bremen");

        assertThat(approve.approved()).isTrue();
        assertThat(approve.remember()).isFalse();
        assertThat(approve.text()).isEmpty();
        assertThat(always.approved()).isTrue();
        assertThat(always.remember()).isTrue();
        assertThat(reject.approved()).isFalse();
        assertThat(reject.text()).contains("Not now.");
        assertThat(reply.approved()).isFalse();
        assertThat(reply.text()).contains("Bremen");
    }

    @Test
    void an_approval_as_a_client_takes_it_is_one_of_the_three_approval_answers() {
        assertThat(InterruptionAnswer.approval("c1", true, false)).isEqualTo(InterruptionAnswer.approve("c1"));
        assertThat(InterruptionAnswer.approval("c1", true, true)).isEqualTo(InterruptionAnswer.approveForSession("c1"));
        assertThat(InterruptionAnswer.approval("c1", false, false)).isEqualTo(InterruptionAnswer.reject("c1", ""));
        assertThat(InterruptionAnswer.approval("c1", false, true)).as("remember counts only with approved")
                .isEqualTo(InterruptionAnswer.reject("c1", ""));
    }

    @Test
    void an_answer_stored_before_the_readers_existed_reads_as_it_was_meant() {
        // The map a parked turn kept for an "approve always", as JSON reads it back.
        InterruptionAnswer stored = new InterruptionAnswer("c1", Map.of("approved", true, "remember", true));

        assertThat(stored).isEqualTo(InterruptionAnswer.approveForSession("c1"));
        assertThat(stored.approved()).isTrue();
        assertThat(stored.remember()).isTrue();
    }

    @Test
    void an_answer_without_a_note_or_reply_is_an_answer_without_text() {
        assertThat(InterruptionAnswer.reject("c1", null).answer()).isEqualTo(Map.of("approved", false));
        assertThat(InterruptionAnswer.reject("c1", null).refusal())
                .startsWith("The user did not approve this call. Do not request it again;");
        assertThat(InterruptionAnswer.text("c1", null).text()).isEmpty();
        Map<String, Object> sent = new HashMap<>();
        sent.put("approved", false);
        sent.put("text", null);
        assertThat(new InterruptionAnswer("c1", sent).answer()).as("a client's null note")
                .isEqualTo(Map.of("approved", false));
    }

    @Test
    void a_refusal_ends_each_sentence_once() {
        assertThat(InterruptionAnswer.reject("c1", "Not now.").refusal())
                .startsWith("The user did not approve this call: Not now. Do not request it again;");
        assertThat(InterruptionAnswer.reject("c1", "too risky").refusal())
                .startsWith("The user did not approve this call: too risky. Do not request it again;");
        assertThat(InterruptionAnswer.reject("c1", "").refusal())
                .startsWith("The user did not approve this call. Do not request it again;");
    }

    @Test
    void an_answer_is_written_onto_its_question_in_the_stores_step_and_the_first_one_is_kept() {
        AtomicReference<TurnMessage> stored = new AtomicReference<>(
                TurnMessage.interruption("c1", "delete_file", Interruption.TOOL_APPROVAL, Map.of()).stored("q1"));
        BiFunction<String, UnaryOperator<Map<String, Object>>, TurnMessage> update = (id, change) ->
                stored.updateAndGet(message -> message.withMetadata(change.apply(message.metadata())));
        TurnMessage question = stored.get();

        Optional<TurnMessage> first = InterruptionAnswer.approve("c1").writeOnto(question, false, update);
        // Written from the question as it was read before the first answer: the step sees what is stored.
        Optional<TurnMessage> second = InterruptionAnswer.reject("c1", "no").writeOnto(question, true, update);

        assertThat(first).contains(stored.get());
        assertThat(second).isEmpty();
        assertThat(stored.get().id()).isEqualTo("q1");
        assertThat(stored.get().interruptionAnswer()).contains(InterruptionAnswer.approve("c1"));
        assertThat(stored.get().interruptionTimedOut()).isFalse();
        assertThat(stored.get().interruptionAnsweredAt()).isPresent();
    }
}

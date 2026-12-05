package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;

/** An interruption is a call that waits, named by the call; its two kinds of the loop read typed. */
class InterruptionTest {

    private static final ToolCall CALL = ToolCall.of("c1", "bash", Map.of("command", "ls"));

    /**
     * Without a call an interruption had no id: {@link Interruption#id()} threw a
     * NullPointerException later, where the session told what was asked. It is refused where it is made.
     */
    @Test
    void an_interruption_without_a_call_is_refused_where_it_is_made() {
        assertThatThrownBy(() -> new Interruption(TurnId.of("t1"), SessionId.of("s1"), Interruption.USER_INPUT, null,
                Map.of(Interruption.QUESTION, "Which one?"), null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("call must not be null");
    }

    @Test
    void an_interruption_is_named_by_the_call_that_waits() {
        assertThat(new Interruption(TurnId.of("t1"), SessionId.of("s1"), Interruption.TOOL_APPROVAL, CALL, Map.of(), null, null).id()).isEqualTo("c1");
    }

    @Test
    void a_tool_approval_reads_as_its_call_and_asks_no_question() {
        Interruption approval = new Interruption(TurnId.of("t1"), SessionId.of("s1"), Interruption.TOOL_APPROVAL, CALL,
                Map.of("tool", "bash"), null, null);

        assertThat(approval.toolApproval()).contains(CALL);
        assertThat(approval.question()).isEmpty();
    }

    @Test
    void a_question_to_the_user_reads_as_the_question_and_is_no_tool_approval() {
        Interruption question = new Interruption(TurnId.of("t1"), SessionId.of("s1"), Interruption.USER_INPUT,
                ToolCall.of("c2", "ask_user", Map.of()), Map.of(Interruption.QUESTION, "Which city?"), null, null);

        assertThat(question.question()).contains("Which city?");
        assertThat(question.toolApproval()).isEmpty();
    }

    @Test
    void a_kind_a_tool_brings_reads_as_neither() {
        Interruption handOff = new Interruption(TurnId.of("t1"), SessionId.of("s1"), "hand_off", CALL, Map.of(Interruption.QUESTION, "x"), null, null);

        assertThat(handOff.toolApproval()).isEmpty();
        assertThat(handOff.question()).isEmpty();
    }
}

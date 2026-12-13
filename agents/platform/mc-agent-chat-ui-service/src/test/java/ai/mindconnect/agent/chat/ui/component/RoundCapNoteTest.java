package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;

/** An answer given at the round cap says so under its text, from what the stored message keeps; any other does not. */
class RoundCapNoteTest {

    private static final SessionId SESSION = SessionId.of("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @Test
    void an_answer_at_the_round_cap_carries_a_note_with_the_cap() {
        String bubble = MessageComponent.userBubble(SESSION, TurnMessage.assistant("Prices found so far.").atRoundCap(5));

        assertThat(bubble).startsWith("Prices found so far.").contains("round cap of 5 tool rounds");
    }

    @Test
    void an_answer_before_the_round_cap_has_no_note() {
        assertThat(MessageComponent.userBubble(SESSION, TurnMessage.assistant("Done."))).isEqualTo("Done.");
    }
}

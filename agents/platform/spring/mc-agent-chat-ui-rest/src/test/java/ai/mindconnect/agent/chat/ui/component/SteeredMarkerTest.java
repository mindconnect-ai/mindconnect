package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;

/** A message said into a running turn is the user's bubble with a mark that it came during the turn. */
class SteeredMarkerTest {

    private static final SessionId SESSION = SessionId.of("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @Test
    void a_message_taken_into_the_running_turn_says_it_was_sent_during_the_turn() {
        TurnMessage steered = TurnMessage.user("Use the other file.")
                .withMetadata(Map.of(SessionStreamEvent.Steered.STEERING, true));

        assertThat(MessageComponent.userBubble(SESSION, steered))
                .startsWith("Use the other file.").contains("sent during the turn");
    }

    @Test
    void a_message_that_opened_its_turn_has_no_mark() {
        assertThat(MessageComponent.userBubble(SESSION, TurnMessage.user("Hello."))).isEqualTo("Hello.");
    }
}

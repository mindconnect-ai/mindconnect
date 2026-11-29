package ai.mindconnect.agentrest.stream;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.TurnId;

/** A message of the user that entered the running turn reaches the client as the user's. */
class TurnFrameTranslatorTest {

    private static final TurnId TURN = TurnId.of("t1");

    @Test
    void a_steering_message_of_the_own_turn_is_a_steered_frame_with_its_text_and_id() {
        SessionEvent steered = SessionEvent.of(SessionId.of("s1"), TURN, null,
                new SessionStreamEvent.Steered("m1", "Skip vendor C."));

        TurnFrame frame = new TurnFrameTranslator(TURN).frame(steered).orElseThrow();

        assertThat(frame.type()).isEqualTo("steered");
        assertThat(frame.text()).isEqualTo("Skip vendor C.");
        assertThat(frame.taskId()).isEqualTo("m1");
    }

    @Test
    void a_steering_message_of_a_sub_agents_turn_is_not_streamed() {
        SessionEvent steered = SessionEvent.of(SessionId.of("child"), TurnId.of("t2"), null,
                new SessionStreamEvent.Steered("m1", "Skip vendor C."));

        assertThat(new TurnFrameTranslator(TURN).frame(steered)).isEmpty();
    }
}

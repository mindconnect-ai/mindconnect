package ai.mindconnect.agentrest.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.TurnId;

/**
 * A message of the user that entered the running turn reaches the client as the user's; an
 * approval a sub-agent asks for names the turn that waits, and its settling is a frame of its own.
 */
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

    @Test
    void an_approval_a_sub_agent_asks_for_names_the_turn_that_waits() {
        SessionEvent asked = SessionEvent.of(SessionId.of("s1"), TURN, null,
                new TurnInterruptionEvent.ApprovalRequested("b1", "b1", "bash", Map.of(), "child", "t2"));

        TurnFrame frame = new TurnFrameTranslator(TURN).frame(asked).orElseThrow();

        assertThat(frame.type()).isEqualTo("approval_requested");
        assertThat(frame.text()).isEqualTo("b1");
        assertThat(frame.subSessionId()).isEqualTo("child");
        assertThat(frame.turnId()).isEqualTo("t2");
    }

    @Test
    void an_approval_that_no_longer_waits_is_an_approval_resolved_frame() {
        SessionEvent resolved = SessionEvent.of(SessionId.of("s1"), TurnId.of("t2"), null,
                new SessionStreamEvent.ApprovalResolved("b1", "b1", "child", "t2",
                        SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT));

        TurnFrame frame = new TurnFrameTranslator(TURN).frame(resolved).orElseThrow();

        assertThat(frame.type()).isEqualTo("approval_resolved");
        assertThat(frame.text()).isEqualTo("b1");
        assertThat(frame.subSessionId()).isEqualTo("child");
        assertThat(frame.turnId()).isEqualTo("t2");
        assertThat(frame.verdict()).isEqualTo("TIMED_OUT");
    }
}

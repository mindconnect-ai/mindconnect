package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import org.junit.jupiter.api.Test;

/** What an approval for the session covers beside the answer itself is kept apart from the caller's answers. */
class InterruptionAnswerDispatcherTest {

    private static final TurnId TURN = TurnId.of("t1");

    @Test
    void an_approval_for_the_session_covers_the_other_open_calls_of_the_tool_in_its_turn_and_names_none_the_caller_answered() {
        List<Interruption> open = List.of(approval("c1", "bash", TURN), approval("c2", "bash", TURN),
                approval("c3", "deploy", TURN), approval("c4", "bash", TurnId.of("t2")), approval("c5", "bash", TURN));
        List<InterruptionAnswer> answers = List.of(InterruptionAnswer.approveForSession("c1"), InterruptionAnswer.reject("c5", "no"));

        assertThat(InterruptionAnswerDispatcher.sessionApprovals(answers, open)).containsExactly(InterruptionAnswer.approve("c2"));
    }

    @Test
    void an_approval_for_this_once_covers_nothing_beside_its_call() {
        List<Interruption> open = List.of(approval("c1", "bash", TURN), approval("c2", "bash", TURN));

        assertThat(InterruptionAnswerDispatcher.sessionApprovals(List.of(InterruptionAnswer.approve("c1")), open)).isEmpty();
    }

    private static Interruption approval(String callId, String tool, TurnId turnId) {
        return new Interruption(turnId, SessionId.of("s1"), Interruption.TOOL_APPROVAL, ToolCall.of(callId, tool, Map.of()), Map.of(), null, null);
    }
}

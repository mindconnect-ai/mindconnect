package ai.mindconnect.agent.session.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.view.TurnEventView.InterruptionRequested;

/** What a question on the view asks reads typed, as {@link Interruption} reads it. */
class InterruptionRequestedTest {

    private static InterruptionRequested asked(String kind, Map<String, Object> details) {
        return new InterruptionRequested(new Interruption(TurnId.of("t1"), SessionId.of("s1"), kind,
                ai.mindconnect.agent.loop.domain.ToolCall.of("c1", "bash", Map.of()), details, null, null));
    }

    @Test
    void an_approval_reads_as_the_arguments_the_tool_runs_with_and_asks_no_question() {
        InterruptionRequested approval = asked(Interruption.TOOL_APPROVAL,
                Map.of(Interruption.ARGUMENTS, Map.of("command", "ls"), Interruption.QUESTION, "x"));

        assertThat(approval.runsWith()).isEqualTo(Map.of("command", "ls"));
        assertThat(approval.question()).isEmpty();
    }

    @Test
    void an_approval_counts_for_the_session_unless_it_says_it_would_not() {
        assertThat(asked(Interruption.TOOL_APPROVAL, Map.of()).approvableForSession()).isTrue();
        assertThat(asked(Interruption.TOOL_APPROVAL, Map.of(Interruption.FOR_SESSION, true)).approvableForSession()).isTrue();
        assertThat(asked(Interruption.TOOL_APPROVAL, Map.of(Interruption.FOR_SESSION, false)).approvableForSession()).isFalse();
    }

    @Test
    void a_question_to_the_user_reads_as_the_question_and_runs_with_nothing() {
        InterruptionRequested question = asked(Interruption.USER_INPUT, Map.of(Interruption.QUESTION, "Which city?"));

        assertThat(question.question()).contains("Which city?");
        assertThat(question.runsWith()).isEmpty();
    }
}

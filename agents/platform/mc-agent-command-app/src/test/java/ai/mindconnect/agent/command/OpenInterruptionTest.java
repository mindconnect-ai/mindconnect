package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;

/** The line {@code mc} prints for what waits: an approval with what the tool runs with, a question with its words. */
class OpenInterruptionTest {

    private static String line(String kind, ToolCall call, Map<String, Object> details) {
        return OpenInterruption.of(new Interruption(TurnId.of("t1"), SessionId.of("s1"), kind, call, details, null, null)).line();
    }

    @Test
    void an_approval_is_printed_with_the_arguments_the_tool_runs_with() {
        assertThat(line(Interruption.TOOL_APPROVAL, ToolCall.of("c1", "bash", Map.of("command", "ls")),
                Map.of(Interruption.ARGUMENTS, Map.of("command", "ls -l"))))
                .isEqualTo("interruption c1: tool_approval bash {command=ls -l} (session s1)");
    }

    @Test
    void a_question_to_the_user_is_printed_below_the_call_that_asks_it() {
        assertThat(line(Interruption.USER_INPUT, ToolCall.of("q1", "ask_user", Map.of(Interruption.QUESTION, "Which city?")),
                Map.of(Interruption.QUESTION, "Which city?")))
                .isEqualTo("interruption q1: user_input ask_user {} (session s1)" + System.lineSeparator()
                        + "  question: Which city?");
    }
}

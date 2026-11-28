package ai.mindconnect.agent.capabilities.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;

class AskUserToolTest {

    @Test
    void a_question_holds_the_call_open_as_user_input() {
        ToolOutput output = new AskUserTool().execute(new ToolCall("c1", AskUserTool.NAME,
                Map.of(AskUserTool.QUESTION, "Which city?")));

        assertThat(output).isEqualTo(ToolOutput.interrupt(Interruption.USER_INPUT,
                Map.of(AskUserTool.QUESTION, "Which city?")));
    }

    @Test
    void a_call_without_a_question_is_an_error_the_model_reads() {
        assertThat(new AskUserTool().execute(new ToolCall("c1", AskUserTool.NAME, Map.of())))
                .isEqualTo(ToolOutput.failed("Error: ask_user needs a question"));
    }
}

package ai.mindconnect.agent.api.service.llm;

import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The test of an LLM config answers the finish reason as the model ended, and none where there is none. */
class LlmConfigTestResultTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void a_finish_reason_is_written_as_given_and_none_is_left_out() throws Exception {
        assertThat(json.writeValueAsString(LlmConfigTestResult.of(LlmConfigTestService.Result.ok("hi", 1, 2, 3,
                "stop")))).contains("\"finishReason\":\"stop\"");
        assertThat(json.writeValueAsString(LlmConfigTestResult.of(LlmConfigTestService.Result.error("down", 3))))
                .doesNotContain("finishReason");
    }
}

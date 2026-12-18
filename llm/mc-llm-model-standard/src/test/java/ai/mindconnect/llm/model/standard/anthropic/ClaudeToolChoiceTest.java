package ai.mindconnect.llm.model.standard.anthropic;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import okhttp3.OkHttpClient;

/** The tool choice as the Messages API reads it: an object with a type, and the tool's name for one tool. */
class ClaudeToolChoiceTest {

    private static final ToolDefinition WEATHER = ToolDefinition.of("get_weather", "The weather", Map.of("type", "object"));

    private final TestModelSettings config =
            TestModelSettings.of("https://api.anthropic.com", "claude-test", 0.7, 4096, Map.of());
    private final ClaudeChatModel chatModel = new ClaudeChatModel(new OkHttpClient(), TestJson.MAPPER);

    private String choiceOf(ToolChoice choice) throws Exception {
        LlmChatModelRequest request = config.request(List.of(LlmMessage.user("Weather in Berlin?")), List.of(WEATHER), choice);
        return chatModel.buildRequestNode(request).path("tool_choice").toString();
    }

    @Test
    void every_choice_but_auto_is_sent_as_its_type() throws Exception {
        assertThat(choiceOf(ToolChoice.AUTO)).isEmpty();
        assertThat(choiceOf(ToolChoice.NONE)).isEqualTo("{\"type\":\"none\"}");
        assertThat(choiceOf(ToolChoice.ANY)).isEqualTo("{\"type\":\"any\"}");
        assertThat(choiceOf(ToolChoice.tool("get_weather"))).isEqualTo("{\"type\":\"tool\",\"name\":\"get_weather\"}");
    }
}

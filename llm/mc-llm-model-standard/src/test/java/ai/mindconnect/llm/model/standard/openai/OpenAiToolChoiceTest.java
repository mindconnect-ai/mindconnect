package ai.mindconnect.llm.model.standard.openai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import okhttp3.OkHttpClient;

/** The tool choice as OpenAI's Chat Completions and Responses APIs, and the servers that speak Chat Completions, read it. */
class OpenAiToolChoiceTest {

    private static final ToolDefinition WEATHER = ToolDefinition.of("get_weather", "The weather", Map.of("type", "object"));

    private final TestModelSettings config = TestModelSettings.of("https://api.openai.com", "gpt-test", 0.7, 4096, Map.of());
    private final OpenAiCompatibleChatModel chat =
            new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER, StandardLlmModelProviderId.LM_STUDIO.id());
    private final OpenAiResponsesChatModel responses = new OpenAiResponsesChatModel(new OkHttpClient(), TestJson.MAPPER);

    private LlmChatModelRequest request(ToolChoice choice) {
        return config.request(List.of(LlmMessage.user("Weather in Berlin?")), List.of(WEATHER), choice);
    }

    @Test
    void chat_completions_sends_no_choice_for_auto_and_the_named_value_otherwise() throws Exception {
        assertThat(chat.buildRequestNode(request(ToolChoice.AUTO)).has("tool_choice")).isFalse();
        assertThat(chat.buildRequestNode(request(ToolChoice.NONE)).path("tool_choice").asText()).isEqualTo("none");
        assertThat(chat.buildRequestNode(request(ToolChoice.ANY)).path("tool_choice").asText()).isEqualTo("required");
        assertThat(chat.buildRequestNode(request(ToolChoice.tool("get_weather"))).path("tool_choice").toString())
                .isEqualTo("{\"type\":\"function\",\"function\":{\"name\":\"get_weather\"}}");
    }

    @Test
    void the_responses_api_sends_no_choice_for_auto_and_the_named_value_otherwise() {
        assertThat(responses.buildRequestNode(request(ToolChoice.AUTO)).has("tool_choice")).isFalse();
        assertThat(responses.buildRequestNode(request(ToolChoice.NONE)).path("tool_choice").asText()).isEqualTo("none");
        assertThat(responses.buildRequestNode(request(ToolChoice.ANY)).path("tool_choice").asText()).isEqualTo("required");
        assertThat(responses.buildRequestNode(request(ToolChoice.tool("get_weather"))).path("tool_choice").toString())
                .isEqualTo("{\"type\":\"function\",\"name\":\"get_weather\"}");
    }

    @Test
    void a_request_without_tools_sends_no_choice() throws Exception {
        LlmChatModelRequest withoutTools = config.request(List.of(LlmMessage.user("hi")), List.of(), ToolChoice.NONE);

        assertThat(chat.buildRequestNode(withoutTools).has("tool_choice")).isFalse();
        assertThat(responses.buildRequestNode(withoutTools).has("tool_choice")).isFalse();
    }
}

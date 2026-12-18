package ai.mindconnect.llm.model.standard.gemini;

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

/** The tool choice as Gemini reads it: the function-calling mode, with the allowed name for one tool. */
class GeminiToolChoiceTest {

    private static final ToolDefinition WEATHER = ToolDefinition.of("get_weather", "The weather", Map.of("type", "object"));

    private final TestModelSettings config =
            TestModelSettings.of("https://generativelanguage.googleapis.com", "gemini-test", 0.7, 4096, Map.of());
    private final GeminiChatModel chatModel = new GeminiChatModel(new OkHttpClient(), TestJson.MAPPER);

    private String configOf(ToolChoice choice) throws Exception {
        LlmChatModelRequest request = config.request(List.of(LlmMessage.user("Weather in Berlin?")), List.of(WEATHER), choice);
        return chatModel.buildRequestNode(request).path("toolConfig").path("functionCallingConfig").toString();
    }

    @Test
    void every_choice_but_auto_is_sent_as_the_function_calling_mode() throws Exception {
        assertThat(configOf(ToolChoice.AUTO)).isEmpty();
        assertThat(configOf(ToolChoice.NONE)).isEqualTo("{\"mode\":\"NONE\"}");
        assertThat(configOf(ToolChoice.ANY)).isEqualTo("{\"mode\":\"ANY\"}");
        assertThat(configOf(ToolChoice.tool("get_weather")))
                .isEqualTo("{\"mode\":\"ANY\",\"allowedFunctionNames\":[\"get_weather\"]}");
    }
}

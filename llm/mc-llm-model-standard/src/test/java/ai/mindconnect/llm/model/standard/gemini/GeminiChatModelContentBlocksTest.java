package ai.mindconnect.llm.model.standard.gemini;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.domain.LlmContent;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import com.fasterxml.jackson.databind.JsonNode;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A user message with media as Gemini parts: text as {@code text}, media as {@code inline_data}. */
class GeminiChatModelContentBlocksTest {

    private final GeminiChatModel chatModel =
            new GeminiChatModel(new OkHttpClient(), TestJson.MAPPER);

    private final TestModelSettings config = TestModelSettings.of("https://generativelanguage.googleapis.com", "gemini-2.0-flash", 0.7, 8192, Map.of());

    @Test
    void textOnlyMessagesAreOneTextPart() throws Exception {
        LlmChatModelRequest req = config.request(List.of(LlmMessage.user("hi")));

        JsonNode parts = chatModel.buildRequestNode(req)
                .path("contents").path(0).path("parts");

        assertThat(parts).hasSize(1);
        assertThat(parts.get(0).path("text").asText()).isEqualTo("hi");
    }

    @Test
    void mediaMessagesBecomeInlineDataParts() throws Exception {
        LlmMessage user = LlmMessage.user(List.of(
                new LlmContent.Text("what is this?"),
                new LlmContent.Image("QUJD", "image/png"),
                new LlmContent.Document("UERG", "application/pdf", "spec.pdf")));
        LlmChatModelRequest req = config.request(List.of(user));

        JsonNode turn = chatModel.buildRequestNode(req)
                .path("contents").path(0);
        JsonNode parts = turn.path("parts");

        assertThat(turn.path("role").asText()).isEqualTo("user");
        assertThat(parts).hasSize(3);
        assertThat(parts.get(0).path("text").asText()).isEqualTo("what is this?");
        assertThat(parts.get(1).path("inline_data").path("mime_type").asText()).isEqualTo("image/png");
        assertThat(parts.get(1).path("inline_data").path("data").asText()).isEqualTo("QUJD");
        assertThat(parts.get(2).path("inline_data").path("mime_type").asText()).isEqualTo("application/pdf");
        assertThat(parts.get(2).path("inline_data").path("data").asText()).isEqualTo("UERG");
    }

    @Test
    void a_tool_result_names_the_function_it_answers_not_the_call_id() throws Exception {
        LlmChatModelRequest req = config.request(List.of(
                LlmMessage.user("weather?"),
                LlmMessage.assistantWithToolCalls(List.of(
                        new ToolCall("gemini-call-0", "get_weather", Map.of("city", "Bern")))),
                LlmMessage.tool("gemini-call-0", "sunny")));

        JsonNode response = chatModel.buildRequestNode(req)
                .path("contents").path(2).path("parts").path(0).path("functionResponse");

        assertThat(response.path("name").asText()).isEqualTo("get_weather");
        assertThat(response.path("response").path("content").asText()).isEqualTo("sunny");
    }

    @Test
    void a_model_turn_that_says_something_before_its_call_keeps_the_text_as_its_first_part() throws Exception {
        LlmChatModelRequest req = config.request(List.of(
                LlmMessage.user("weather?"),
                LlmMessage.assistantWithToolCalls(List.of(
                        new ToolCall("gemini-call-0", "get_weather", Map.of("city", "Bern")))).withText("Let me check."),
                LlmMessage.tool("gemini-call-0", "sunny")));

        JsonNode parts = chatModel.buildRequestNode(req).path("contents").path(1).path("parts");

        assertThat(parts.get(0).path("text").asText()).isEqualTo("Let me check.");
        assertThat(parts.get(1).path("functionCall").path("name").asText()).isEqualTo("get_weather");
    }
}

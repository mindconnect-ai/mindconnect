package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.domain.LlmContent;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import com.fasterxml.jackson.databind.JsonNode;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a user message with media reaches a Chat Completions endpoint: as the
 * content array — and how a text-only one does not: as the plain string it
 * always was, so an endpoint that never learned arrays sees no difference.
 */
class OpenAiChatModelContentBlocksTest {

    private final OpenAiCompatibleChatModel chatModel =
            new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER, StandardLlmModelProviderId.OPENAI.id());

    private final TestModelSettings config = TestModelSettings.of("https://api.openai.com", "gpt-5", 0.7, 4096, Map.of());

    @Test
    void textOnlyMessagesStayPlainStrings() throws Exception {
        LlmChatModelRequest req = config.request(
                List.of(LlmMessage.system("be brief"), LlmMessage.user("hi"), LlmMessage.assistant("hello")));

        JsonNode messages = chatModel.buildRequestNode(req).path("messages");

        assertThat(messages).hasSize(3);
        assertThat(messages.get(1).path("content").isTextual()).isTrue();
        assertThat(messages.get(1).path("content").asText()).isEqualTo("hi");
    }

    @Test
    void mediaMessagesBecomeTheContentArray() throws Exception {
        LlmMessage user = LlmMessage.user(List.of(
                new LlmContent.Text("what is this?"),
                new LlmContent.Image("QUJD", "image/png"),
                new LlmContent.Document("UERG", "application/pdf", "spec.pdf")));
        LlmChatModelRequest req = config.request(List.of(user));

        JsonNode content = chatModel.buildRequestNode(req)
                .path("messages").path(0).path("content");

        assertThat(content.isArray()).isTrue();
        assertThat(content).hasSize(3);
        assertThat(content.get(0).path("type").asText()).isEqualTo("text");
        assertThat(content.get(0).path("text").asText()).isEqualTo("what is this?");
        assertThat(content.get(1).path("type").asText()).isEqualTo("image_url");
        assertThat(content.get(1).path("image_url").path("url").asText())
                .isEqualTo("data:image/png;base64,QUJD");
        assertThat(content.get(2).path("type").asText()).isEqualTo("file");
        assertThat(content.get(2).path("file").path("filename").asText()).isEqualTo("spec.pdf");
        assertThat(content.get(2).path("file").path("file_data").asText())
                .isEqualTo("data:application/pdf;base64,UERG");
    }

    @Test
    void aServerWithoutFileBlocksGetsTheDocumentAsANote() throws Exception {
        // LM Studio, Ollama, Groq, … answer an unknown content type with a 400.
        OpenAiCompatibleChatModel lmStudio = new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER,
                StandardLlmModelProviderId.LM_STUDIO.id());
        TestModelSettings local = TestModelSettings.of("http://localhost:1234", "some-vision-model", 0.7, 4096, Map.of());
        LlmMessage user = LlmMessage.user(List.of(
                new LlmContent.Text("summarise"),
                new LlmContent.Image("QUJD", "image/png"),
                new LlmContent.Document("UERG", "application/pdf", "spec.pdf")));

        JsonNode content = lmStudio.buildRequestNode(local.request(List.of(user))).path("messages").path(0).path("content");

        assertThat(content).hasSize(3);
        assertThat(content.get(1).path("type").asText()).as("images are universal").isEqualTo("image_url");
        assertThat(content.get(2).path("type").asText()).isEqualTo("text");
        assertThat(content.get(2).path("text").asText())
                .contains("document attached: spec.pdf (application/pdf)")
                .contains("takes no file blocks");
    }

    @Test
    void anAssistantTurnThatCallsToolsCarriesItsTextAsContent() throws Exception {
        LlmChatModelRequest req = config.request(List.of(LlmMessage.user("weather?"),
                LlmMessage.assistantWithToolCalls(List.of(new ToolCall("c1",
                        "get_weather", Map.of()))).withText("Let me check."),
                LlmMessage.assistantWithToolCalls(List.of(new ToolCall("c2",
                        "get_weather", Map.of())))));

        JsonNode messages = chatModel.buildRequestNode(req).path("messages");

        assertThat(messages.get(1).path("content").asText()).isEqualTo("Let me check.");
        assertThat(messages.get(1).path("tool_calls")).hasSize(1);
        assertThat(messages.get(2).path("content").isNull()).isTrue();
    }
}

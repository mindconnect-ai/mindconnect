package ai.mindconnect.llm.model.standard.anthropic;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.api.domain.LlmContent;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import com.fasterxml.jackson.databind.JsonNode;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** A user message with media as Anthropic content blocks; text-only stays a string. */
class ClaudeChatModelContentBlocksTest {

    private final ClaudeChatModel chatModel =
            new ClaudeChatModel(new OkHttpClient(), TestJson.MAPPER);

    private final TestModelSettings config = TestModelSettings.of("https://api.anthropic.com", "claude-sonnet-4-6", 0.7, 8192, Map.of());

    @Test
    void textOnlyMessagesStayPlainStrings() throws Exception {
        LlmChatModelRequest req = config.request(List.of(LlmMessage.system("be brief"), LlmMessage.user("hi")));

        JsonNode root = chatModel.buildRequestNode(req);

        assertThat(root.path("system").asText()).isEqualTo("be brief");
        assertThat(root.path("messages").path(0).path("content").isTextual()).isTrue();
        assertThat(root.path("messages").path(0).path("content").asText()).isEqualTo("hi");
    }

    @Test
    void mediaMessagesBecomeContentBlocksWithBase64Sources() throws Exception {
        LlmMessage user = LlmMessage.user(List.of(
                new LlmContent.Text("what is this?"),
                new LlmContent.Image("QUJD", "image/png"),
                new LlmContent.Document("UERG", "application/pdf", "spec.pdf")));
        LlmChatModelRequest req = config.request(List.of(user));

        JsonNode message = chatModel.buildRequestNode(req)
                .path("messages").path(0);
        JsonNode content = message.path("content");

        assertThat(message.path("role").asText()).isEqualTo("user");
        assertThat(content.isArray()).isTrue();
        assertThat(content).hasSize(3);
        assertThat(content.get(0).path("type").asText()).isEqualTo("text");
        assertThat(content.get(0).path("text").asText()).isEqualTo("what is this?");
        assertThat(content.get(1).path("type").asText()).isEqualTo("image");
        assertThat(content.get(1).path("source").path("type").asText()).isEqualTo("base64");
        assertThat(content.get(1).path("source").path("media_type").asText()).isEqualTo("image/png");
        assertThat(content.get(1).path("source").path("data").asText()).isEqualTo("QUJD");
        assertThat(content.get(2).path("type").asText()).isEqualTo("document");
        assertThat(content.get(2).path("source").path("media_type").asText()).isEqualTo("application/pdf");
        assertThat(content.get(2).path("source").path("data").asText()).isEqualTo("UERG");
        assertThat(content.get(2).path("title").asText()).isEqualTo("spec.pdf");
    }
}

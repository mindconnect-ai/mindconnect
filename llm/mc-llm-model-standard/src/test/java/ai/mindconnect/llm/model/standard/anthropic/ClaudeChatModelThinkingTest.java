package ai.mindconnect.llm.model.standard.anthropic;

import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import ai.mindconnect.llm.model.domain.ThinkingBlock;
import ai.mindconnect.llm.model.domain.ToolCall;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the generic additionalParams channel renders the correct
 * Anthropic wire fields (thinking / output_config.effort) and that temperature
 * is suppressed when adaptive thinking is on (Opus 4.7/4.8 reject sampling
 * params under adaptive thinking).
 */
class ClaudeChatModelThinkingTest {

    private final ObjectMapper mapper = TestJson.MAPPER;
    private final ClaudeChatModel chatModel =
            new ClaudeChatModel(new OkHttpClient(), mapper);

    private TestModelSettings config(Map<String, Object> additionalParams) {
        return TestModelSettings.of("https://api.anthropic.com", "claude-opus-4-8", 0.7, 8192, additionalParams);
    }

    @Test
    void adaptiveThinking_rendersThinkingAndEffort_andSuppressesTemperature() throws Exception {
        TestModelSettings cfg = config(Map.of("thinking", "adaptive", "effort", "high",
                "thinkingDisplay", "summarized"));
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("hi")));

        JsonNode root = chatModel.buildRequestNode(req);

        assertThat(root.path("thinking").path("type").asText()).isEqualTo("adaptive");
        assertThat(root.path("thinking").path("display").asText()).isEqualTo("summarized");
        assertThat(root.path("output_config").path("effort").asText()).isEqualTo("high");
        assertThat(root.has("temperature")).isFalse();
    }

    @Test
    void noThinkingParams_keepsTemperature_andOmitsThinking() throws Exception {
        TestModelSettings cfg = config(Map.of());
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("hi")));

        JsonNode root = chatModel.buildRequestNode(req);

        assertThat(root.has("thinking")).isFalse();
        assertThat(root.has("output_config")).isFalse();
        assertThat(root.has("temperature")).isTrue();
    }

    @Test
    void thinkingDisabled_rendersDisabled_andKeepsTemperature() throws Exception {
        TestModelSettings cfg = config(Map.of("thinking", "disabled"));
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("hi")));

        JsonNode root = chatModel.buildRequestNode(req);

        assertThat(root.path("thinking").path("type").asText()).isEqualTo("disabled");
        assertThat(root.has("temperature")).isTrue();
    }

    @Test
    void replay_rendersThinkingBlocksBeforeToolUse() throws Exception {
        TestModelSettings cfg = config(Map.of("thinking", "adaptive"));
        // An assistant turn carrying a thinking block + two tool calls, as it
        // would be reconstructed from history before a follow-up request.
        LlmMessage assistant = LlmMessage.assistantWithToolCalls(
                List.of(new ThinkingBlock("thinking",
                        "User wants two cities. I'll call get_weather twice.",
                        null, "SIG-abc==")),
                List.of(new ToolCall("toolu_01A", "get_weather", Map.of("city", "Berlin"), null),
                        new ToolCall("toolu_01B", "get_weather", Map.of("city", "Hamburg"), null)));
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("weather?"), assistant));

        JsonNode root = chatModel.buildRequestNode(req);

        // messages[1] is the assistant turn; its content must be
        // [thinking, tool_use, tool_use] in that exact order.
        JsonNode content = root.path("messages").path(1).path("content");
        assertThat(content.get(0).path("type").asText()).isEqualTo("thinking");
        assertThat(content.get(0).path("thinking").asText())
                .isEqualTo("User wants two cities. I'll call get_weather twice.");
        assertThat(content.get(0).path("signature").asText()).isEqualTo("SIG-abc==");
        assertThat(content.get(1).path("type").asText()).isEqualTo("tool_use");
        assertThat(content.get(1).path("id").asText()).isEqualTo("toolu_01A");
        assertThat(content.get(2).path("type").asText()).isEqualTo("tool_use");
        assertThat(content.get(2).path("id").asText()).isEqualTo("toolu_01B");
    }

    @Test
    void replay_rendersRedactedThinkingBlock() throws Exception {
        TestModelSettings cfg = config(Map.of("thinking", "adaptive"));
        LlmMessage assistant = LlmMessage.assistantWithToolCalls(
                List.of(new ThinkingBlock("redacted_thinking", null, "ENCRYPTED==", null)),
                List.of(new ToolCall("toolu_01A", "get_weather", Map.of("city", "Berlin"), null)));
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("weather?"), assistant));

        JsonNode content = chatModel.buildRequestNode(req)
                .path("messages").path(1).path("content");

        assertThat(content.get(0).path("type").asText()).isEqualTo("redacted_thinking");
        assertThat(content.get(0).path("data").asText()).isEqualTo("ENCRYPTED==");
        assertThat(content.get(0).has("thinking")).isFalse();
        assertThat(content.get(1).path("type").asText()).isEqualTo("tool_use");
    }

    @Test
    void replay_rendersTheTextBeforeTheToolUseAfterTheThinking() throws Exception {
        TestModelSettings cfg = config(Map.of("thinking", "adaptive"));
        LlmMessage assistant = LlmMessage.assistantWithToolCalls(
                List.of(new ThinkingBlock("thinking", "Look it up.", null, "SIG==")),
                List.of(new ToolCall("toolu_01A", "get_weather", Map.of("city", "Berlin"), null)))
                .withText("Let me check the weather.");
        LlmChatModelRequest req = cfg.request(List.of(LlmMessage.user("weather?"), assistant));

        JsonNode content = chatModel.buildRequestNode(req).path("messages").path(1).path("content");

        assertThat(content).hasSize(3);
        assertThat(content.get(0).path("type").asText()).isEqualTo("thinking");
        assertThat(content.get(1).path("type").asText()).isEqualTo("text");
        assertThat(content.get(1).path("text").asText()).isEqualTo("Let me check the weather.");
        assertThat(content.get(2).path("type").asText()).isEqualTo("tool_use");
    }
}

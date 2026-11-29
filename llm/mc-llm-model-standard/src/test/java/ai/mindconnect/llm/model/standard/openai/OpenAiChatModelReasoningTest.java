package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.standard.TestJson;
import ai.mindconnect.llm.model.standard.ToolCallBuilder;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.TestModelSettings;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.ToolDefinition;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reasoning on an OpenAI-compatible endpoint: the effort goes out as
 * {@code reasoning_effort}, and the model's thoughts come back as thinking
 * deltas from whichever field the server puts them in.
 */
class OpenAiChatModelReasoningTest {

    private final OpenAiCompatibleChatModel chatModel =
            new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER, StandardLlmModelProviderId.LM_STUDIO.id());

    /** The same protocol, bound to OpenAI's own server reached through Chat Completions. */
    private final OpenAiCompatibleChatModel openAiChatModel = new OpenAiCompatibleChatModel(new OkHttpClient(),
            TestJson.MAPPER, StandardLlmModelProviderId.OPENAI_CHAT_COMPLETIONS.id());

    private static LlmChatModelRequest request(Map<String, Object> additionalParams) {
        return TestModelSettings.of("http://localhost:1234", "qwen3-8b", 0.7, 4096, additionalParams)
                .request(List.of(LlmMessage.user("hi")));
    }

    private static LlmChatModelRequest openAi(String model, Map<String, Object> additionalParams) {
        return TestModelSettings.of("https://api.openai.com", model, 0.7, 4096, additionalParams)
                .request(List.of(LlmMessage.user("hi")));
    }

    @Test
    void reasoningEffortFromTheConfigGoesOnTheWire() throws Exception {
        JsonNode root = chatModel.buildRequestNode(request(Map.of("reasoning_effort", "high")));
        assertThat(root.path("reasoning_effort").asText()).isEqualTo("high");
    }

    @Test
    void noEffortNoField() throws Exception {
        assertThat(chatModel.buildRequestNode(request(Map.of()))
                .has("reasoning_effort")).isFalse();
        assertThat(chatModel.buildRequestNode(request(Map.of("reasoning_effort", " ")))
                .has("reasoning_effort")).isFalse();
    }

    @Test
    void openAiGetsTheFieldOnlyWithAReasoningModel() throws Exception {
        OpenAiCompatibleChatModel openAi = new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER,
                StandardLlmModelProviderId.OPENAI.id());
        assertThat(openAi.buildRequestNode(openAi("gpt-4o", Map.of("reasoning_effort", "high")))
                .has("reasoning_effort")).isFalse();

        assertThat(openAi.buildRequestNode(openAi("gpt-5", Map.of("reasoning_effort", "high")))
                .path("reasoning_effort").asText()).isEqualTo("high");
    }

    @Test
    void fromGpt56OnChatCompletionsToolsForceTheEffortToNone() throws Exception {
        TestModelSettings gpt56 = TestModelSettings.of("https://api.openai.com", "gpt-5.6-luna", 0.7, 4096,
                Map.of("reasoning_effort", "high"));
        LlmChatModelRequest withTools = gpt56.request(List.of(LlmMessage.user("hi")),
                List.of(new ToolDefinition("get_time", "now", Map.of("type", "object"))));
        assertThat(openAiChatModel.buildRequestNode(withTools).path("reasoning_effort").asText()).isEqualTo("none");
        // without tools the configured effort stays
        assertThat(openAiChatModel.buildRequestNode(gpt56.request(List.of(LlmMessage.user("hi"))))
                .path("reasoning_effort").asText()).isEqualTo("high");
    }

    @Test
    void onlyGpt56AndLaterRefuseToolsWithReasoning() {
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-5.6")).isTrue();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-5.6-luna")).isTrue();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-5.10-mini")).isTrue();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-6")).isTrue();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-5.5")).isFalse();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-5-mini")).isFalse();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("gpt-4o")).isFalse();
        assertThat(OpenAiModelPolicy.refusesToolsWithReasoningOnChat("o3")).isFalse();
    }

    @Test
    void openAiThroughChatCompletionsIsStillOpenAi() throws Exception {
        assertThat(openAiChatModel.buildRequestNode(openAi("gpt-4o", Map.of("reasoning_effort", "high")))
                .has("reasoning_effort")).isFalse();
        assertThat(openAiChatModel.endpointUrl(new LlmModelEndpoint("https://api.openai.com", "sk-test"), "gpt-4o"))
                .isEqualTo("https://api.openai.com/v1/chat/completions");
    }

    @Test
    void reasoningContentFieldBecomesAThinkingDelta() {
        List<LlmChatStreamChunk> chunks = parse(
                "{\"choices\":[{\"delta\":{\"reasoning_content\":\"Let me see\"}}]}",
                "{\"choices\":[{\"delta\":{\"reasoning_content\":null,\"content\":\"42\"}}]}");
        assertThat(chunks).containsExactly(
                new LlmChatStreamChunk.ThinkingDelta(0, "thinking", "Let me see", null, null),
                new LlmChatStreamChunk.TextDelta("42"));
    }

    @Test
    void reasoningFieldBecomesAThinkingDeltaToo() {
        List<LlmChatStreamChunk> chunks = parse("{\"choices\":[{\"delta\":{\"reasoning\":\"hmm\"}}]}");
        assertThat(chunks).containsExactly(
                new LlmChatStreamChunk.ThinkingDelta(0, "thinking", "hmm", null, null));
    }

    @Test
    void inlineThinkTagsAreCutOutOfTheContent() {
        List<LlmChatStreamChunk> chunks = parse(
                "{\"choices\":[{\"delta\":{\"content\":\"<think>step one\"}}]}",
                "{\"choices\":[{\"delta\":{\"content\":\" step two</think>The\"}}]}",
                "{\"choices\":[{\"delta\":{\"content\":\" answer\"}}]}");
        assertThat(chunks).containsExactly(
                new LlmChatStreamChunk.ThinkingDelta(0, "thinking", "step one", null, null),
                new LlmChatStreamChunk.ThinkingDelta(0, "thinking", " step two", null, null),
                new LlmChatStreamChunk.TextDelta("The"),
                new LlmChatStreamChunk.TextDelta(" answer"));
    }

    @Test
    void aServerThatRefusesTheEffortGetsTheRequestAgainWithoutIt() throws Exception {
        // gpt-5.4-mini with function tools on Chat Completions: below the gpt-5.6 line of the model rules,
        // so the field goes out, and OpenAI refuses it.
        String refusal = "{\"error\":{\"message\":\"Function tools with reasoning_effort are not supported for "
                + "gpt-5.4-mini in /v1/chat/completions. To use function tools, use /v1/responses or set "
                + "reasoning_effort to 'none'.\",\"type\":\"invalid_request_error\",\"param\":\"reasoning_effort\"}}";
        String stream = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"},\"finish_reason\":null}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                + "data: [DONE]\n\n";
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = server(bodies, List.of(new Answer(400, "application/json", refusal),
                new Answer(200, "text/event-stream", stream)));
        try {
            List<LlmChatStreamChunk> chunks = new ArrayList<>();
            openAiChatModel.chatStreaming(endpoint(server), withTools(), chunks::add,
                    Cancellation.none(), LlmCallListener.NOOP);

            assertThat(bodies).hasSize(2);
            assertThat(bodies.get(0)).contains("\"reasoning_effort\":\"medium\"");
            assertThat(bodies.get(1)).doesNotContain("reasoning_effort").contains("get_weather");
            assertThat(chunks).contains(new LlmChatStreamChunk.TextDelta("hi"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anotherBadRequestIsNotRetried() throws Exception {
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = server(bodies, List.of(new Answer(400, "application/json",
                "{\"error\":{\"message\":\"Invalid value for messages\",\"param\":\"messages\"}}")));
        try {
            assertThatThrownBy(() -> openAiChatModel.chatStreaming(
                    endpoint(server), withTools(), chunk -> { },
                    Cancellation.none(), LlmCallListener.NOOP))
                    .hasMessageContaining("400");
            assertThat(bodies).hasSize(1);
        } finally {
            server.stop(0);
        }
    }

    private static LlmModelEndpoint endpoint(HttpServer server) {
        return new LlmModelEndpoint("http://127.0.0.1:" + server.getAddress().getPort(), "sk-test");
    }

    /** gpt-5.4-mini with a medium effort and one function tool. */
    private static LlmChatModelRequest withTools() {
        return TestModelSettings.of("unused", "gpt-5.4-mini", 0.7, 4096, Map.of("reasoning_effort", "medium"))
                .request(List.of(LlmMessage.user("hi")),
                        List.of(ToolDefinition.of("get_weather", "weather", Map.of("type", "object"))));
    }

    private record Answer(int status, String contentType, String body) {}

    /** Answers the chat completions endpoint with {@code answers} in turn, recording each request body. */
    private static HttpServer server(List<String> bodies, List<Answer> answers) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Answer answer = answers.get(Math.min(bodies.size(), answers.size()) - 1);
            byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", answer.contentType());
            exchange.sendResponseHeaders(answer.status(), body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return server;
    }

    private List<LlmChatStreamChunk> parse(String... payloads) {
        List<LlmChatStreamChunk> chunks = new ArrayList<>();
        Map<Integer, ToolCallBuilder> builders = new TreeMap<>();
        ThinkTagSplitter splitter = new ThinkTagSplitter();
        for (String payload : payloads) {
            chatModel.parseOpenAiDelta(payload, builders, splitter, chunks::add);
        }
        return chunks;
    }
}

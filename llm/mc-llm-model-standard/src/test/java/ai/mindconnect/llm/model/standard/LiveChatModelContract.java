package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.LlmParameterMap;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.LlmChatResponse;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.ToolCall;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What every chat model does against its real provider: streams a reply,
 * streams a tool call, answers in text when no tool may be called, tells the
 * listener about a rejected key, and stops when the caller cancels. A subclass names the chat model and its target and
 * gates itself on {@link LiveTestEnvironment}. Live models can answer off-script; a
 * rare red run means that, not a broken adapter.
 */
public abstract class LiveChatModelContract {

    protected abstract LlmChatModel chatModel();

    protected abstract Target target();

    /** Where a live test sends its calls, which model it asks, and with which parameters. */
    protected record Target(LlmModelEndpoint endpoint, String model, LlmParameterMap additionalParams) {

        LlmChatModelRequest request(List<LlmMessage> messages, List<ToolDefinition> tools) {
            return request(messages, tools, ToolChoice.AUTO);
        }

        LlmChatModelRequest request(List<LlmMessage> messages, List<ToolDefinition> tools, ToolChoice toolChoice) {
            return new LlmChatModelRequest(model, messages, tools, toolChoice, 0.0, 2048, additionalParams);
        }

        Target withApiKey(String apiKey) {
            return new Target(new LlmModelEndpoint(endpoint.baseUrl(), apiKey), model, additionalParams);
        }
    }

    /**
     * A client like the runtime's: no read timeout, because a reasoning model
     * sends its first byte after it has thought, which takes longer than
     * OkHttp's default ten seconds. The call timeout is the test's safety net.
     */
    protected static OkHttpClient httpClient() {
        return new OkHttpClient.Builder()
                .readTimeout(Duration.ZERO)
                .callTimeout(Duration.ofMinutes(3))
                .build();
    }

    /** A hosted model: deterministic where the model takes a temperature, room for reasoning. */
    protected static Target target(String baseUrl, String model, String apiKey, Map<String, Object> additionalParams) {
        return new Target(new LlmModelEndpoint(baseUrl, apiKey), model, new LlmParameterMap(additionalParams));
    }

    @Test
    void streams_a_reply_and_reports_the_call_to_the_listener() {
        Target target = target();
        LlmChatModelRequest request = target.request(List.of(
                LlmMessage.system("Answer with a single word."),
                LlmMessage.user("What colour is a clear daytime sky?")), List.of());
        List<LlmChatStreamChunk> chunks = new ArrayList<>();
        List<LlmCallEvent> events = new ArrayList<>();

        chatModel().chatStreaming(target.endpoint(), request, chunks::add, Cancellation.none(), events::add);

        assertThat(text(chunks)).containsIgnoringCase("blue");
        LlmChatStreamChunk.Done done = (LlmChatStreamChunk.Done) chunks.get(chunks.size() - 1);
        assertThat(done.finishReason()).isEqualTo(FinishReason.STOP);
        assertThat(done.inputTokens()).isPositive();
        assertThat(done.outputTokens()).isPositive();

        assertThat(events).hasSize(1);
        LlmCallEvent event = events.get(0);
        assertThat(event.modelName()).isEqualTo(target.model());
        assertThat(event.requestJson()).contains("clear daytime sky");
        assertThat(event.responseEvents()).isNotEmpty();
        assertThat(event.errorStatus()).isNull();
        assertThat(event.response().text()).containsIgnoringCase("blue");
    }

    @Test
    void streams_a_tool_call_whose_arguments_parse() {
        Target target = target();
        ToolDefinition weather = ToolDefinition.of("get_weather", "The current weather in a city",
                Map.of("type", "object",
                        "properties", Map.of("city", Map.of("type", "string", "description", "The city")),
                        "required", List.of("city")));
        LlmChatModelRequest request = target.request(List.of(
                LlmMessage.system("Use the get_weather tool for any weather question."),
                LlmMessage.user("What is the weather in Berlin right now?")), List.of(weather));
        List<LlmCallEvent> events = new ArrayList<>();

        LlmChatResponse response = chatModel().chat(target.endpoint(), request, Cancellation.none(), events::add);

        assertThat(response.toolCalls()).hasSize(1);
        ToolCall call = response.toolCalls().get(0);
        assertThat(call.name()).isEqualTo("get_weather");
        assertThat(call.id()).isNotBlank();
        assertThat(String.valueOf(call.arguments().get("city"))).containsIgnoringCase("Berlin");

        assertThat(events).hasSize(1);
        assertThat(events.get(0).response().toolCalls()).extracting(ToolCall::name).containsExactly("get_weather");
    }

    /**
     * The closing call of a turn at its round cap: the tools stay on offer and the model's own tool
     * calls stand in the history, as the providers want them, but no tool may be called — the model
     * answers in text, told so in the instructions as the loop tells it.
     */
    @Test
    void a_request_that_allows_no_tool_is_answered_in_text_with_tools_and_tool_calls_in_the_history() {
        Target target = target();
        ToolDefinition weather = ToolDefinition.of("get_weather", "The current weather in a city",
                Map.of("type", "object",
                        "properties", Map.of("city", Map.of("type", "string", "description", "The city")),
                        "required", List.of("city")));
        LlmMessage question = LlmMessage.user("What is the weather in Berlin right now?");
        LlmChatResponse first = chatModel().chat(target.endpoint(), target.request(List.of(
                LlmMessage.system("Use the get_weather tool for any weather question."), question),
                List.of(weather)), Cancellation.none(), event -> { });
        assertThat(first.toolCalls()).isNotEmpty();
        List<LlmMessage> messages = new ArrayList<>(List.of(LlmMessage.system(
                "Use the get_weather tool for any weather question.\n\nYou may call no more tools in this turn. "
                        + "Answer now with what you have found, and say what remains open."),
                question, LlmMessage.assistantWithToolCalls(first.toolCalls())));
        first.toolCalls().forEach(call -> messages.add(LlmMessage.tool(call.id(), "12 degrees, light rain.")));

        LlmChatResponse closing = chatModel().chat(target.endpoint(),
                target.request(messages, List.of(weather), ToolChoice.NONE), Cancellation.none(), event -> { });

        assertThat(closing.toolCalls()).isEmpty();
        assertThat(closing.text()).contains("12");
    }

    @Test
    void a_rejected_key_fails_with_its_status_and_reaches_the_listener() {
        Target target = target().withApiKey("not-a-key");
        LlmChatModelRequest request = target.request(List.of(LlmMessage.user("hi")), List.of());
        List<LlmCallEvent> events = new ArrayList<>();

        assertThatThrownBy(() -> chatModel().chatStreaming(target.endpoint(), request, chunk -> { }, Cancellation.none(), events::add))
                .isInstanceOf(RuntimeException.class)
                .hasMessageMatching("(?s).* stream error: 4\\d\\d( \\(.*\\))?");

        assertThat(events).isNotEmpty();
        LlmCallEvent event = events.get(events.size() - 1);
        assertThat(event.errorStatus()).isBetween(400, 499);
        assertThat(event.errorBody()).isNotBlank();
        assertThat(event.responseEvents()).isEmpty();
    }

    @Test
    void cancelling_mid_stream_ends_without_a_done_chunk() {
        Target target = target();
        LlmChatModelRequest request = target.request(List.of(
                LlmMessage.user("Count from 1 to 300, one number per line, nothing else.")), List.of());
        Cancellation cancellation = Cancellation.none();
        List<LlmChatStreamChunk> chunks = new ArrayList<>();
        List<LlmCallEvent> events = new ArrayList<>();

        chatModel().chatStreaming(target.endpoint(), request, chunk -> {
            chunks.add(chunk);
            if (chunk instanceof LlmChatStreamChunk.TextDelta) cancellation.cancel();
        }, cancellation, events::add);

        assertThat(chunks).anyMatch(LlmChatStreamChunk.TextDelta.class::isInstance);
        assertThat(chunks).noneMatch(LlmChatStreamChunk.Done.class::isInstance);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).errorStatus()).isNull();
    }

    private static String text(List<LlmChatStreamChunk> chunks) {
        StringBuilder text = new StringBuilder();
        for (LlmChatStreamChunk chunk : chunks) {
            if (chunk instanceof LlmChatStreamChunk.TextDelta delta) text.append(delta.text());
        }
        return text.toString();
    }
}

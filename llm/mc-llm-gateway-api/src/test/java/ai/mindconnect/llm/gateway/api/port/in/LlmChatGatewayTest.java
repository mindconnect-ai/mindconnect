package ai.mindconnect.llm.gateway.api.port.in;

import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmCallEvent;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatResponse;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.ToolCall;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LlmChatGatewayTest {

    private static final ToolCall WEATHER = new ToolCall("call_1", "weather", Map.of("city", "Berlin"));

    /** A chat that streams two text deltas, a tool call fragment and the end, then reports the call. */
    private static final LlmChatGateway STREAMING = (request, handler, cancellation, listener) -> {
        handler.accept(new LlmChatStreamChunk.TextDelta("Hello, "));
        handler.accept(new LlmChatStreamChunk.TextDelta("world"));
        handler.accept(new LlmChatStreamChunk.ToolCallDelta(0, "call_1", "weather", "{\"ci", null));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.TOOL_CALLS, 12, 7, 0, 0));
        listener.onCall(new LlmCallEvent(Instant.now(), 5, request.configName(), "m", 12, 7, 0, 0, "tool_calls",
                "{}", List.of(), new LlmCallEvent.ResponseSummary("Hello, world", List.of(WEATHER)), null, null));
    };

    @Test
    void the_blocking_chat_returns_the_whole_answer_with_the_parsed_tool_calls() {
        LlmChatResponse response = STREAMING.chat(LlmChatGatewayRequest.of("chat", List.of(LlmMessage.user("hi"))));

        assertThat(response).isEqualTo(new LlmChatResponse("Hello, world", List.of(WEATHER), FinishReason.TOOL_CALLS, 12, 7, 0, 0));
    }

    @Test
    void the_blocking_chat_hands_the_call_event_to_the_listener_too() {
        List<LlmCallEvent> events = new ArrayList<>();

        STREAMING.chat(LlmChatGatewayRequest.of("chat", List.of(LlmMessage.user("hi"))),
                Cancellation.none(), events::add);

        assertThat(events).singleElement().extracting(LlmCallEvent::llmConfigName).isEqualTo("chat");
    }
}

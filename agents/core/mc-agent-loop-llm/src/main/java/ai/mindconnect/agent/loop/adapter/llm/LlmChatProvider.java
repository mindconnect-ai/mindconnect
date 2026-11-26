package ai.mindconnect.agent.loop.adapter.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.runtime.api.domain.Cancellation;
import ai.mindconnect.llm.runtime.api.domain.FinishReason;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.domain.LlmResponse;
import ai.mindconnect.llm.runtime.api.domain.LlmResponseCollector;
import ai.mindconnect.llm.runtime.api.domain.LlmStreamChunk;
import ai.mindconnect.llm.runtime.api.domain.ToolCall;
import ai.mindconnect.llm.runtime.api.port.in.LlmChat;

/**
 * The loop's model on an {@link LlmChat}. The loop hands over only the history,
 * so the instructions and the tools on offer are fixed when the provider is
 * made, described in the loop's own {@link ToolDefinition}. The chat is the routing gateway, which finds the config by name, or
 * {@link LlmGatewayChat} for one provider with the config in hand.
 *
 * <p>Passes text, tool calls and tool results; images, documents and thinking
 * blocks of earlier answers are not sent again.
 */
public final class LlmChatProvider implements LlmProvider {

    private final LlmChat chat;
    private final String configName;
    private final String instructions;
    private final List<ai.mindconnect.llm.runtime.api.domain.ToolDefinition> tools;
    private final Map<String, Cancellation> inFlight = new ConcurrentHashMap<>();

    public LlmChatProvider(LlmChat chat, String configName, String instructions, List<ToolDefinition> tools) {
        this.chat = chat;
        this.configName = configName;
        this.instructions = instructions;
        this.tools = tools.stream()
                .map(tool -> ai.mindconnect.llm.runtime.api.domain.ToolDefinition.of(
                        tool.name(), tool.description(), tool.parametersSchema()))
                .toList();
    }

    @Override
    public LlmAnswer ask(String requestId, String sessionId, List<TurnMessage> history, TurnEventListener events) {
        LlmRequest request = LlmRequest.streaming(configName, messages(history), tools);
        LlmResponseCollector collector = new LlmResponseCollector();
        Cancellation cancellation = new Cancellation();
        inFlight.put(requestId, cancellation);
        try {
            chat.chatStreaming(request, chunk -> {
                collector.accept(chunk);
                report(chunk, events);
            }, cancellation, collector::onCall);
        } finally {
            inFlight.remove(requestId);
        }
        return answer(collector.response());
    }

    @Override
    public void cancel(String requestId) {
        Cancellation cancellation = inFlight.get(requestId);
        if (cancellation != null) {
            cancellation.cancel();
        }
    }

    private List<LlmMessage> messages(List<TurnMessage> history) {
        List<LlmMessage> messages = new ArrayList<>();
        if (instructions != null && !instructions.isBlank()) {
            messages.add(LlmMessage.system(instructions));
        }
        for (TurnMessage message : history) {
            switch (message.type()) {
                case USER -> messages.add(LlmMessage.user(message.text()));
                case ASSISTANT -> messages.add(LlmMessage.assistant(message.text()));
                case TOOL_CALL -> messages.add(LlmMessage.assistantWithToolCalls(message.toolCalls().stream()
                        .map(call -> new ToolCall(call.callId(), call.name(), call.arguments()))
                        .toList()));
                case TOOL_RESULT -> messages.add(LlmMessage.tool((String) message.metadata().get("callId"),
                        message.text()));
                case TOOL_DISPATCHED -> { }
            }
        }
        return messages;
    }

    private static void report(LlmStreamChunk chunk, TurnEventListener events) {
        switch (chunk) {
            case LlmStreamChunk.TextDelta delta -> events.onEvent(new TurnStreamEvent.TextDelta(delta.text()));
            case LlmStreamChunk.ThinkingDelta thinking when thinking.textFragment() != null ->
                    events.onEvent(new TurnStreamEvent.Thinking(thinking.textFragment()));
            default -> { }
        }
    }

    private static LlmAnswer answer(LlmResponse response) {
        List<TurnMessage> messages = new ArrayList<>();
        if (response.text() != null && !response.text().isBlank()) {
            messages.add(TurnMessage.assistant(response.text()));
        }
        if (!response.toolCalls().isEmpty()) {
            messages.add(TurnMessage.toolCalls(response.toolCalls().stream()
                    .map(call -> new TurnMessage.ToolCall(call.id(), call.name(), call.arguments()))
                    .toList()));
        }
        Usage usage = new Usage(response.inputTokens(), response.outputTokens());
        return new LlmAnswer(messages, usage, response.finishReason() == FinishReason.LENGTH);
    }
}

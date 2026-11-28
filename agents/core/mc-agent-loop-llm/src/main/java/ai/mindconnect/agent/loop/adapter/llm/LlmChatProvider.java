package ai.mindconnect.agent.loop.adapter.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.runtime.api.domain.Cancellation;
import ai.mindconnect.llm.runtime.api.domain.FinishReason;
import ai.mindconnect.llm.runtime.api.domain.LlmContent;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.domain.LlmResponse;
import ai.mindconnect.llm.runtime.api.domain.LlmResponseCollector;
import ai.mindconnect.llm.runtime.api.domain.LlmStreamChunk;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;

/**
 * The loop's model on an {@link LlmChatService}: the prompt the round puts together —
 * the agent's model settings, instructions, tools, conversation — translated into a
 * gateway request; an agent that names no model runs on the default config. The chat is
 * the routing gateway, which finds the config by name, or
 * {@link LlmGatewayChatService} for one provider with the config in hand.
 *
 * <p>Passes text, tool calls and tool results, and images and documents the
 * user message carries inline. A part the gateway cannot take — audio, or media
 * named by URL or file id — fails the call instead of going missing unnoticed.
 * Thinking blocks of earlier answers are not sent again.
 */
public final class LlmChatProvider implements LlmProvider {

    private final LlmChatService chat;
    private final String defaultConfig;
    private final Map<String, Cancellation> inFlight = new ConcurrentHashMap<>();

    /** @param defaultConfig the config an agent runs on when its model settings name none */
    public LlmChatProvider(LlmChatService chat, String defaultConfig) {
        this.chat = chat;
        this.defaultConfig = defaultConfig;
    }

    @Override
    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
        LlmRequest request = LlmRequestMapper.streaming(prompt.modelSettings(), defaultConfig, messages(prompt),
                offered(prompt));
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

    private static List<ai.mindconnect.llm.runtime.api.domain.ToolDefinition> offered(LlmPrompt prompt) {
        return prompt.tool().stream()
                .map(tool -> ai.mindconnect.llm.runtime.api.domain.ToolDefinition.of(
                        tool.name(), tool.description(), tool.parametersSchema()))
                .toList();
    }

    private static List<LlmMessage> messages(LlmPrompt prompt) {
        List<LlmMessage> messages = new ArrayList<>();
        if (!prompt.instructions().isBlank()) {
            messages.add(LlmMessage.system(prompt.instructions()));
        }
        for (TurnMessage message : prompt.history()) {
            switch (message.type()) {
                case USER -> messages.add(LlmMessage.user(message.content().stream()
                        .map(LlmChatProvider::llmContent).toList()));
                case ASSISTANT -> messages.add(LlmMessage.assistant(message.text()));
                case TOOL_CALL -> messages.add(LlmMessage.assistantWithToolCalls(message.toolCalls().stream()
                        .map(call -> new ai.mindconnect.llm.runtime.api.domain.ToolCall(call.callId(), call.toolName(), call.arguments()))
                        .toList()));
                case TOOL_RESULT -> messages.add(LlmMessage.tool((String) message.metadata().get("callId"),
                        message.text()));
                case TOOL_DISPATCHED -> { }
            }
        }
        return messages;
    }

    private static LlmContent llmContent(ContentPart part) {
        return switch (part) {
            case ContentPart.Text text -> new LlmContent.Text(text.text());
            case ContentPart.Image image when image.source() instanceof MediaSource.Inline inline ->
                    new LlmContent.Image(inline.base64Data(), inline.mediaType());
            case ContentPart.Document document when document.source() instanceof MediaSource.Inline inline ->
                    new LlmContent.Document(inline.base64Data(), inline.mediaType(), document.name());
            default -> throw new IllegalArgumentException("The LLM gateway takes text, and images and documents "
                    + "inline; it cannot take " + part.getClass().getSimpleName() + sourceOf(part));
        };
    }

    private static String sourceOf(ContentPart part) {
        MediaSource source = switch (part) {
            case ContentPart.Image image -> image.source();
            case ContentPart.Document document -> document.source();
            case ContentPart.Audio audio -> audio.source();
            case ContentPart.Text ignored -> null;
        };
        return source == null ? "" : " from " + source.getClass().getSimpleName();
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
                    .map(call -> new ToolCall(call.id(), call.name(), call.arguments()))
                    .toList()));
        }
        Usage usage = new Usage(response.inputTokens(), response.outputTokens());
        return new LlmAnswer(messages, usage, response.finishReason() == FinishReason.LENGTH);
    }
}

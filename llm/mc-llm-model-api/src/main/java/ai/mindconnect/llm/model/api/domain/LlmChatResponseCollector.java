package ai.mindconnect.llm.model.api.domain;

import java.util.List;

/**
 * Folds one streamed chat call into an {@link LlmChatResponse}, for the blocking
 * {@code chat} of both {@code LlmChatGateway} and {@code LlmChatModel}. Feed it every
 * chunk and the call event. The tool calls come from the event, because the
 * adapter has already reassembled and parsed them there; the deltas are only
 * fragments. Thinking is dropped: only the streaming tool loop replays it.
 * One instance per call, used on the calling thread.
 */
public final class LlmChatResponseCollector {

    private final StringBuilder text = new StringBuilder();
    private FinishReason finishReason;
    private int inputTokens;
    private int outputTokens;
    private int cachedInputTokens;
    private int reasoningTokens;
    private LlmCallEvent call;

    public void accept(LlmChatStreamChunk chunk) {
        switch (chunk) {
            case LlmChatStreamChunk.TextDelta delta -> text.append(delta.text());
            case LlmChatStreamChunk.ToolCallDelta ignored -> { }
            case LlmChatStreamChunk.ThinkingDelta ignored -> { }
            case LlmChatStreamChunk.Done done -> {
                finishReason = done.finishReason();
                inputTokens = done.inputTokens();
                outputTokens = done.outputTokens();
                cachedInputTokens = done.cachedInputTokens();
                reasoningTokens = done.reasoningTokens();
            }
        }
    }

    public void onCall(LlmCallEvent event) {
        call = event;
    }

    public LlmChatResponse response() {
        List<ToolCall> toolCalls = call == null || call.response() == null
                ? List.of() : List.copyOf(call.response().toolCalls());
        return new LlmChatResponse(text.toString(), toolCalls, finishReason, inputTokens, outputTokens,
                cachedInputTokens, reasoningTokens);
    }
}

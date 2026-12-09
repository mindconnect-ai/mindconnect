package ai.mindconnect.llm.model.domain;

import java.util.List;

/**
 * The result of a blocking chat call: the stream folded into one text plus the
 * complete tool calls.
 *
 * @param text         the full reply text; may be empty if the model only called tools
 * @param inputTokens  prompt tokens reported by the provider
 * @param outputTokens completion tokens reported by the provider
 * @param cachedInputTokens the part of {@code inputTokens} read from the provider's cache
 * @param reasoningTokens   the part of {@code outputTokens} the model spent thinking
 */
public record LlmChatResponse(
        String text,
        List<ToolCall> toolCalls,
        FinishReason finishReason,
        int inputTokens,
        int outputTokens,
        int cachedInputTokens,
        int reasoningTokens
) {}

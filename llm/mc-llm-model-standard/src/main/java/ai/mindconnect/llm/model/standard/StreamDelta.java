package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.api.domain.FinishReason;

/**
 * What one SSE block contributed to the answer, as the chat model's stream
 * loop books it: the text that went to the handler, how many text deltas,
 * and the finish reason and token counts when the block carried them.
 *
 * @param inputTokens       every input token the provider bills, cached ones included
 * @param outputTokens      every output token the provider bills, reasoning included
 * @param cachedInputTokens the part of {@code inputTokens} read from the provider's cache
 * @param reasoningTokens   the part of {@code outputTokens} spent thinking
 * @param endOfStream the block said the stream is over, as OpenAI's {@code [DONE]} does
 */
public record StreamDelta(String text, int textDeltas, FinishReason finishReason,
                          int inputTokens, int outputTokens, int cachedInputTokens, int reasoningTokens,
                          boolean endOfStream) {

    public static final StreamDelta NONE = new StreamDelta(null, 0, null, 0, 0, 0, 0, false);
    public static final StreamDelta END = new StreamDelta(null, 0, null, 0, 0, 0, 0, true);

    /** What a block that carried only text contributed. */
    public static StreamDelta text(String text) {
        return new StreamDelta(text, 1, null, 0, 0, 0, 0, false);
    }
}

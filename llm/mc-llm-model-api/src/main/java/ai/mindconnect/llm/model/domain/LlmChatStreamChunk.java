package ai.mindconnect.llm.model.domain;

/**
 * One chunk of an {@code LlmChatModel.chatStreaming} response. The handler
 * receives a sequence of these in arrival order; the stream always ends with
 * exactly one {@link Done}.
 * <p>
 * Tool-call arguments arrive in fragments — multiple {@link ToolCallDelta}s
 * with the same {@code index} accumulate name and arguments incrementally,
 * matching the OpenAI streaming wire format.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface LlmChatStreamChunk
        permits LlmChatStreamChunk.TextDelta, LlmChatStreamChunk.ToolCallDelta,
                LlmChatStreamChunk.ThinkingDelta, LlmChatStreamChunk.Done {

    /** A piece of assistant text. Always non-empty. */
    record TextDelta(String text) implements LlmChatStreamChunk {}

    /**
     * A fragment of a reasoning ("thinking") block. {@code index} groups
     * fragments of the same block. {@code type} (e.g. "thinking",
     * "redacted_thinking") arrives with the first fragment; {@code textFragment}
     * accumulates readable reasoning; {@code signature} and {@code data} arrive
     * once — see {@link ThinkingBlock}.
     */
    record ThinkingDelta(int index, String type, String textFragment,
                         String signature, String data)
            implements LlmChatStreamChunk {}

    /**
     * A fragment of a tool call. {@code index} groups fragments belonging to
     * the same call (the LLM may interleave several parallel calls).
     * Any of {@code id}, {@code name}, {@code argumentsFragment} may be null
     * — they are filled across multiple deltas as the LLM produces them.
     * <p>
     * {@code thoughtSignature} is a Gemini-specific opaque token that must be
     * echoed back in conversation history (see {@link ToolCall}); null for all
     * other providers.
     */
    record ToolCallDelta(int index, String id, String name, String argumentsFragment,
                         String thoughtSignature)
            implements LlmChatStreamChunk {

        /** Delta without a thought signature (OpenAI, Anthropic). */
        public ToolCallDelta(int index, String id, String name, String argumentsFragment) {
            this(index, id, name, argumentsFragment, null);
        }
    }

    /**
     * Terminal chunk. {@code finishReason} tells the caller whether the model
     * stopped normally ({@link FinishReason#STOP}) or wants to call tools
     * ({@link FinishReason#TOOL_CALLS}). Token counts are populated when the
     * provider reports usage; otherwise they are 0.
     *
     * @param inputTokens       every input token the provider bills, the ones read from its
     *                          cache and the ones written to it included
     * @param outputTokens      every output token the provider bills, reasoning included
     * @param cachedInputTokens the part of {@code inputTokens} read from the provider's prompt
     *                          cache; 0 where the provider does not say
     * @param reasoningTokens   the part of {@code outputTokens} the model spent thinking; 0 where
     *                          the provider does not say
     */
    record Done(FinishReason finishReason, int inputTokens, int outputTokens,
                int cachedInputTokens, int reasoningTokens)
            implements LlmChatStreamChunk {}
}

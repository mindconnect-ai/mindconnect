package ai.mindconnect.agent.loop.domain;

/**
 * Token usage of one model call; the turn sums its rounds with {@link #plus}.
 * Runtime-owned on purpose — the protocol module has its own Usage for the
 * wire, mapped at the API edge (concept 16).
 *
 * <p>The totals are what the provider bills as input and output. The two shares lie inside
 * them and are zero where the provider does not report them: they say how much of the input
 * came from the provider's prompt cache, which a price may charge less for, and how much of
 * the output the model spent thinking.
 *
 * @param inputTokens       every input token, those read from or written to the cache included
 * @param outputTokens      every output token, reasoning included
 * @param cachedInputTokens the part of {@code inputTokens} read from the provider's cache
 * @param reasoningTokens   the part of {@code outputTokens} spent thinking
 */
public record Usage(long inputTokens, long outputTokens, long cachedInputTokens, long reasoningTokens) {

    public static final Usage ZERO = new Usage(0, 0, 0, 0);

    /** Usage of a provider that tells no cached or reasoning share. */
    public static Usage of(long inputTokens, long outputTokens) {
        return new Usage(inputTokens, outputTokens, 0, 0);
    }

    public Usage plus(Usage other) {
        return new Usage(inputTokens + other.inputTokens, outputTokens + other.outputTokens,
                cachedInputTokens + other.cachedInputTokens, reasoningTokens + other.reasoningTokens);
    }

    public long totalTokens() {
        return inputTokens + outputTokens;
    }
}

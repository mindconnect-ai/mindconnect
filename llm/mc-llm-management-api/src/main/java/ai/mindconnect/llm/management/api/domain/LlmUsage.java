package ai.mindconnect.llm.management.api.domain;

import java.time.LocalDate;

/**
 * Tokens one model used through one LLM config on one day — what a price is looked up by
 * ({@link LlmPriceList#cost}). Any part may be missing where whoever counted did not know it.
 *
 * @param configName the concrete config the calls were served by, as a price names it: an alias
 *                   has no prices, so resolve it first; {@code null} where unknown
 * @param model      the model the provider was asked for; {@code null} where unknown
 * @param day        the UTC day of the calls; {@code null} where unknown
 * @param inputTokens       every input token, those read from the provider's cache included
 * @param cachedInputTokens the part of {@code inputTokens} read from the provider's cache, which a
 *                          price may charge at a rate of its own
 */
public record LlmUsage(String configName, String model, LocalDate day, long inputTokens, long cachedInputTokens,
                       long outputTokens) {

    /** The same tokens under another config: an alias's usage under the config it points at. */
    public LlmUsage withConfigName(String name) {
        return new LlmUsage(name, model, day, inputTokens, cachedInputTokens, outputTokens);
    }
}

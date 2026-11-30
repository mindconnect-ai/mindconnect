package ai.mindconnect.llm.management.api.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * What usages cost at the stored prices: a sum per currency, since prices may be kept in more than
 * one, and the usages no price covers — a model without a price on that day, or a usage that does
 * not say which model it was.
 *
 * @param amountByCurrency the sum per ISO 4217 code, unrounded; empty when nothing was priced
 * @param unpriced         the usages that are not in the sums
 */
public record LlmCost(Map<String, BigDecimal> amountByCurrency, List<LlmUsage> unpriced) {

    public LlmCost {
        amountByCurrency = Map.copyOf(amountByCurrency);
        unpriced = List.copyOf(unpriced);
    }

    /** Whether every usage was priced: the sums are the whole cost. */
    public boolean isComplete() {
        return unpriced.isEmpty();
    }
}

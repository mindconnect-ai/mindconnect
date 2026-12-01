package ai.mindconnect.llm.management.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * An {@link LlmCost} as a person reads it. A cost never hides a gap: where a model had no price on a
 * day, the priced part is shown with "unknown" beside it, so a sum that looks complete is.
 */
public final class LlmCostText {

    /** What a cost says when there was nothing to price. */
    public static final String NOTHING = "–";
    public static final String UNKNOWN = "unknown";

    private LlmCostText() {
    }

    /**
     * The whole cost with a note naming what has no price:
     * {@code 0.0123 USD + unknown (no price for openai/gpt-5 on 2026-11-30)}.
     */
    public static String of(LlmCost cost) {
        if (cost.amountByCurrency().isEmpty() && cost.isComplete()) return NOTHING;
        List<String> parts = amounts(cost);
        if (!cost.isComplete()) {
            parts.add(UNKNOWN + " (no price for "
                    + String.join("; ", cost.unpriced().stream().map(LlmCostText::label).distinct().toList()) + ")");
        }
        return String.join(" + ", parts);
    }

    /** The cost for a table cell, where the row already says which model and day: no note. */
    public static String cell(LlmCost cost) {
        if (cost.amountByCurrency().isEmpty() && cost.isComplete()) return NOTHING;
        List<String> parts = amounts(cost);
        if (!cost.isComplete()) parts.add(UNKNOWN);
        return String.join(" + ", parts);
    }

    /** Each currency on its own, rounded to four decimals, in the order of their codes. */
    private static List<String> amounts(LlmCost cost) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> amount : new TreeMap<>(cost.amountByCurrency()).entrySet()) {
            parts.add(amount.getValue().setScale(4, RoundingMode.HALF_UP).toPlainString() + " " + amount.getKey());
        }
        return parts;
    }

    private static String label(LlmUsage usage) {
        return (usage.configName() == null ? "an unknown config" : usage.configName()) + "/"
                + (usage.model() == null ? "an unknown model" : usage.model())
                + (usage.day() == null ? "" : " on " + usage.day());
    }
}

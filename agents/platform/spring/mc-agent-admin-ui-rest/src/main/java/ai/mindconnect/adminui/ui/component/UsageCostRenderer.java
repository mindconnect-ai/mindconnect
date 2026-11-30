package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.llm.management.api.domain.LlmCost;
import ai.mindconnect.llm.management.api.domain.LlmUsage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Tokens and costs as a person reads them. A cost never hides a gap: where a model had no price
 * on a day, the priced part is shown with "unknown" beside it, so a sum that looks complete is.
 */
public final class UsageCostRenderer {

    /** What a cost says when there was nothing to price. */
    public static final String NOTHING = "–";
    public static final String UNKNOWN = "unknown";

    private UsageCostRenderer() {
    }

    /** {@code 1200 input (300 cached), 80 output (20 reasoning)}; the shares only where non-zero. */
    public static String tokens(Usage usage) {
        if (usage.totalTokens() == 0) return "none";
        return usage.inputTokens() + " input" + share(usage.cachedInputTokens(), "cached")
                + ", " + usage.outputTokens() + " output" + share(usage.reasoningTokens(), "reasoning");
    }

    /**
     * The whole cost with a note naming what has no price:
     * {@code 0.0123 USD + unknown (no price for openai/gpt-5 on 2026-11-30)}.
     */
    public static String cost(LlmCost cost) {
        if (cost.amountByCurrency().isEmpty() && cost.isComplete()) return NOTHING;
        List<String> parts = amounts(cost);
        if (!cost.isComplete()) {
            parts.add(UNKNOWN + " (no price for "
                    + String.join("; ", cost.unpriced().stream().map(UsageCostRenderer::label).toList()) + ")");
        }
        return String.join(" + ", parts);
    }

    /** The cost for a table cell, where the row already says which model and day: no note. */
    public static String costCell(LlmCost cost) {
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

    private static String share(long tokens, String what) {
        return tokens == 0 ? "" : " (" + tokens + " " + what + ")";
    }
}

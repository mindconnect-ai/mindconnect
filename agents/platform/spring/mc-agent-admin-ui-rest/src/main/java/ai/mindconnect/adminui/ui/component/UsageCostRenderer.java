package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.loop.domain.Usage;

/** Tokens as a person reads them; costs read through {@link ai.mindconnect.llm.management.domain.LlmCostText}. */
public final class UsageCostRenderer {

    private UsageCostRenderer() {
    }

    /** {@code 1200 input (300 cached), 80 output (20 reasoning)}; the shares only where non-zero. */
    public static String tokens(Usage usage) {
        if (usage.totalTokens() == 0) return "none";
        return usage.inputTokens() + " input" + share(usage.cachedInputTokens(), "cached")
                + ", " + usage.outputTokens() + " output" + share(usage.reasoningTokens(), "reasoning");
    }

    private static String share(long tokens, String what) {
        return tokens == 0 ? "" : " (" + tokens + " " + what + ")";
    }
}

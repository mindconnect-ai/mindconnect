package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.loop.domain.Usage;

/** Shared by the admin screens: token usage as a person reads it. */
public final class UsageText {

    private UsageText() {
    }

    public static String tokens(Usage usage) {
        if (usage.totalTokens() == 0) return "none";
        return usage.inputTokens() + " input" + share(usage.cachedInputTokens(), "cached")
                + ", " + usage.outputTokens() + " output" + share(usage.reasoningTokens(), "reasoning");
    }

    private static String share(long tokens, String what) {
        return tokens == 0 ? "" : " (" + tokens + " " + what + ")";
    }
}

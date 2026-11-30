package ai.mindconnect.agent.command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.api.domain.SessionUsage;
import ai.mindconnect.llm.management.api.domain.LlmCost;

/**
 * What {@code mc session show} says a session used and cost: the model calls of its own turns,
 * those together with its child sessions, and what the latter cost at the home's prices.
 *
 * @param usage                       the model calls of the session's own turns
 * @param usageIncludingChildSessions those and the calls of every session under it — its sub-agents'
 * @param cost                        what {@code usageIncludingChildSessions} cost, per currency;
 *                                    without the unpriced usages, empty when nothing was priced
 * @param unpriced                    the usages no price covers: a model without a price that day,
 *                                    or one the messages do not name
 */
record SessionUsageSummary(Usage usage, Usage usageIncludingChildSessions, Map<String, BigDecimal> cost,
                           List<Unpriced> unpriced) {

    /** @param llmConfigName {@code null}, like the model and the day, where the messages do not say */
    record Unpriced(String llmConfigName, String modelName, String day, long inputTokens, long outputTokens) {
    }

    static SessionUsageSummary of(SessionUsage usage, SessionUsage includingChildSessions, LlmCost cost) {
        return new SessionUsageSummary(usage.total(), includingChildSessions.total(), cost.amountByCurrency(),
                cost.unpriced().stream().map(each -> new Unpriced(each.configName(), each.model(),
                        each.day() == null ? null : each.day().toString(), each.inputTokens(), each.outputTokens()))
                        .toList());
    }

    /** What {@code mc session show} prints. */
    String lines() {
        String separator = System.lineSeparator();
        return "usage: " + tokens(usage) + "; with child sessions " + tokens(usageIncludingChildSessions) + separator
                + "cost: " + costWords();
    }

    private String costWords() {
        if (usageIncludingChildSessions.totalTokens() == 0) {
            return "none";
        }
        String amounts = cost.isEmpty() ? "unknown" : cost.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(each -> each.getValue().setScale(4, RoundingMode.HALF_UP).toPlainString() + " " + each.getKey())
                .collect(Collectors.joining(" + "));
        if (unpriced.isEmpty()) {
            return amounts;
        }
        return amounts + " (no price for " + unpriced.stream()
                .map(each -> (each.llmConfigName() == null ? "an unnamed model" : each.llmConfigName() + "/" + each.modelName())
                        + (each.day() == null ? "" : " on " + each.day()))
                .distinct().collect(Collectors.joining(", ")) + ")";
    }

    /** The shares inside the totals are named only where the provider reported them. */
    private static String tokens(Usage usage) {
        return usage.inputTokens() + " input"
                + (usage.cachedInputTokens() == 0 ? "" : " (" + usage.cachedInputTokens() + " cached)") + ", "
                + usage.outputTokens() + " output"
                + (usage.reasoningTokens() == 0 ? "" : " (" + usage.reasoningTokens() + " reasoning)") + " tokens";
    }
}

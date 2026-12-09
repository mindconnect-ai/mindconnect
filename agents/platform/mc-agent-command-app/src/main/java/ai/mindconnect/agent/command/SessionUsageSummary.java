package ai.mindconnect.agent.command;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmCostText;
import ai.mindconnect.llm.management.domain.LlmUsage;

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

    static SessionUsageSummary of(SessionUsage usage, SessionUsage usageWithChildren, LlmCost cost) {
        return new SessionUsageSummary(usage.total(), usageWithChildren.total(), cost.amountByCurrency(),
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
        return LlmCostText.of(new LlmCost(cost, unpriced.stream().map(SessionUsageSummary::usage).toList()));
    }

    private static LlmUsage usage(Unpriced unpriced) {
        return new LlmUsage(unpriced.llmConfigName(), unpriced.modelName(),
                unpriced.day() == null ? null : LocalDate.parse(unpriced.day()), unpriced.inputTokens(), 0,
                unpriced.outputTokens());
    }

    /** The shares inside the totals are named only where the provider reported them. */
    private static String tokens(Usage usage) {
        return usage.inputTokens() + " input"
                + (usage.cachedInputTokens() == 0 ? "" : " (" + usage.cachedInputTokens() + " cached)") + ", "
                + usage.outputTokens() + " output"
                + (usage.reasoningTokens() == 0 ? "" : " (" + usage.reasoningTokens() + " reasoning)") + " tokens";
    }
}

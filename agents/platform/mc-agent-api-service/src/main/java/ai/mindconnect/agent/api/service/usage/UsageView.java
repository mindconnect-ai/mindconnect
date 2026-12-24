package ai.mindconnect.agent.api.service.usage;

import java.util.List;

import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.llm.management.domain.LlmCost;

/**
 * The tokens sessions used, sub-agents included, and what they cost by the prices of the LLM configs:
 * {@code cost} in all, {@code costByModel} in the order of {@code usage.byModel}. Usage no price covers is listed
 * as {@code unpriced} and is in no amount.
 */
public record UsageView(SessionUsage usage, LlmCost cost, List<LlmCost> costByModel) {
}

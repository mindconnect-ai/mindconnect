package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.session.api.domain.SessionUsage;
import ai.mindconnect.llm.management.api.domain.LlmCost;

import java.util.List;

/**
 * What one or more sessions used and what that cost at the stored prices.
 *
 * @param usage       the tokens, in all and per model and day
 * @param cost        what all of it cost, and what has no price
 * @param costByModel what each entry of {@code usage.byModel()} cost, in the same order
 */
public record SessionCost(SessionUsage usage, LlmCost cost, List<LlmCost> costByModel) {

    public SessionCost {
        costByModel = List.copyOf(costByModel);
    }
}

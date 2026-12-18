package ai.mindconnect.llm.management.port.in;

import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmUsage;

import java.util.List;

/**
 * What tokens cost at the stored prices. A usage routed through an alias is priced by the config the
 * alias points at today, since an alias has no prices; a broken alias, like an unknown config, leaves
 * its usage unpriced under its own name.
 */
public interface LlmCostService {

    /** What {@code usages} cost together, per currency, and the ones no price covers. */
    LlmCost getCost(List<LlmUsage> usages);

    /**
     * What each of {@code usages} cost on its own, in the same order — one list a table shows a row of
     * each, read with one look at the prices.
     */
    List<LlmCost> getCosts(List<LlmUsage> usages);
}

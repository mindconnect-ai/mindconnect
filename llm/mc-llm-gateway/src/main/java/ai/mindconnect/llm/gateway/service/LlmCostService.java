package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.LlmCost;
import ai.mindconnect.llm.management.api.domain.LlmPriceList;
import ai.mindconnect.llm.management.api.domain.LlmUsage;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.api.port.out.LlmPriceRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What tokens cost at the stored prices. A usage routed through an alias is priced by the config
 * the alias points at today, since an alias has no prices; a broken alias, like an unknown
 * config, leaves its usage unpriced under its own name. Each usage is priced by the period of
 * its config and model that covers its day, its cached input at the price's cached rate where it
 * has one ({@link LlmPriceList#cost}).
 */
public class LlmCostService {

    private final LlmPriceRepository prices;
    private final LlmConfigRepository configs;

    public LlmCostService(LlmPriceRepository prices, LlmConfigRepository configs) {
        this.prices = Objects.requireNonNull(prices, "prices");
        this.configs = Objects.requireNonNull(configs, "configs");
    }

    /** What {@code usages} cost together, per currency, and the ones no price covers. */
    public LlmCost cost(List<LlmUsage> usages) {
        return new LlmPriceList(prices.findAll()).cost(concrete(usages));
    }

    /**
     * What each of {@code usages} cost on its own, in the same order — one list a table shows a
     * row of each, read with one look at the prices.
     */
    public List<LlmCost> costOfEach(List<LlmUsage> usages) {
        LlmPriceList priceList = new LlmPriceList(prices.findAll());
        return concrete(usages).stream().map(usage -> priceList.cost(List.of(usage))).toList();
    }

    private List<LlmUsage> concrete(List<LlmUsage> usages) {
        Map<String, String> concreteByName = new HashMap<>();
        return usages.stream()
                .map(usage -> usage.configName() == null ? usage : usage.withConfigName(
                        concreteByName.computeIfAbsent(usage.configName(), this::concreteName)))
                .toList();
    }

    /** The config an alias points at; any other name, or one that is not stored, as it is. */
    private String concreteName(String configName) {
        return configs.findByName(configName).map(config -> {
            try {
                return config.resolveAlias(name -> configs.findByName(name).orElse(null)).name();
            } catch (IllegalStateException brokenAlias) {
                // An alias whose target is gone or circular prices nothing: its usage stays unpriced.
                return configName;
            }
        }).orElse(configName);
    }
}

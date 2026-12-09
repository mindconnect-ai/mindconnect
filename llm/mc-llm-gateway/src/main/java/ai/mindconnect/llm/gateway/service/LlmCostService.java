package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceList;
import ai.mindconnect.llm.management.domain.LlmUsage;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What tokens cost at the stored prices. A usage routed through an alias is priced by the config
 * the alias points at today, since an alias has no prices; a broken alias, like an unknown
 * config, leaves its usage unpriced under its own name. Each usage is priced by the period of
 * its config and model that covers its day, its cached input at the price's cached rate where it
 * has one ({@link LlmPriceList#cost}).
 */
public class LlmCostService {

    private static final Logger log = LoggerFactory.getLogger(LlmCostService.class);

    private final LlmPriceRepository llmPriceRepository;
    private final LlmConfigRepository llmConfigRepository;
    /** A price without a model is logged once — they are leftovers, not news on every read. */
    private final AtomicBoolean anyModelLogged = new AtomicBoolean();

    public LlmCostService(LlmPriceRepository llmPriceRepository, LlmConfigRepository llmConfigRepository) {
        this.llmPriceRepository = Objects.requireNonNull(llmPriceRepository, "llmPriceRepository");
        this.llmConfigRepository = Objects.requireNonNull(llmConfigRepository, "llmConfigRepository");
    }

    /** What {@code usages} cost together, per currency, and the ones no price covers. */
    public LlmCost cost(List<LlmUsage> usages) {
        return priceList().cost(concrete(usages));
    }

    /**
     * What each of {@code usages} cost on its own, in the same order — one list a table shows a
     * row of each, read with one look at the prices.
     */
    public List<LlmCost> costOfEach(List<LlmUsage> usages) {
        LlmPriceList priceList = priceList();
        return concrete(usages).stream().map(usage -> priceList.cost(List.of(usage))).toList();
    }

    private LlmPriceList priceList() {
        List<LlmPrice> all = llmPriceRepository.findAll();
        all.stream().filter(LlmPrice::anyModel).findFirst()
                .filter(price -> anyModelLogged.compareAndSet(false, true))
                .ifPresent(price -> log.warn("LLM price {} of config '{}' names no model: it prices every model of "
                        + "that config until it is saved with one (logged once — there may be more)",
                        price.id(), price.configName()));
        return new LlmPriceList(all);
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
        return llmConfigRepository.findByName(configName).map(config -> {
            try {
                return config.resolveAlias(name -> llmConfigRepository.findByName(name).orElse(null)).name();
            } catch (IllegalStateException brokenAlias) {
                // An alias whose target is gone or circular prices nothing: its usage stays unpriced.
                return configName;
            }
        }).orElse(configName);
    }
}

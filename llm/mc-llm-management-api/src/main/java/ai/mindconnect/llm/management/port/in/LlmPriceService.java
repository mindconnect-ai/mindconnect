package ai.mindconnect.llm.management.port.in;

import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;

import java.util.List;
import java.util.Optional;

/**
 * The price periods of the LLM configs, kept consistent: a price is for a concrete config that exists
 * and names the model it prices, and the periods of one config and model never overlap — those of
 * different models of one config are independent.
 */
public interface LlmPriceService {

    /** Every period, oldest first. */
    List<LlmPrice> getPrices();

    /** The periods of one config, every model's, oldest first. */
    List<LlmPrice> getPrices(String configName);

    Optional<LlmPrice> findPrice(LlmPriceId id);

    /**
     * Saves a new or changed period after checking it.
     *
     * @throws IllegalArgumentException when the config is unknown or an alias, the model is missing, or
     *                                  the period overlaps another of the same config and model — the
     *                                  message says which, for the form to show
     */
    LlmPrice save(LlmPrice price);

    void delete(LlmPriceId id);
}

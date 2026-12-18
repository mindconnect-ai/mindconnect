package ai.mindconnect.llm.management.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.domain.LlmPriceList;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The {@link LlmPriceService} over the stores. Keeps the price periods of the LLM configs consistent: a price is for a
 * concrete config that exists and names the model it prices, and the periods
 * of one config and model never overlap — those of different models of one
 * config are independent. The model is not checked against the config's: it
 * may be one the config served before, or one it is about to serve.
 *
 * <p>A config removed past the service (a file deleted by hand) leaves its prices
 * behind; they harm nothing and reappear on a new config of the same name.
 */
public class DefaultLlmPriceService implements LlmPriceService {

    private final LlmPriceRepository llmPriceRepository;
    private final LlmConfigRepository llmConfigRepository;

    public DefaultLlmPriceService(LlmPriceRepository llmPriceRepository, LlmConfigRepository llmConfigRepository) {
        this.llmPriceRepository = Objects.requireNonNull(llmPriceRepository, "llmPriceRepository");
        this.llmConfigRepository = Objects.requireNonNull(llmConfigRepository, "llmConfigRepository");
    }

    @Override
    public List<LlmPrice> getPrices() {
        return llmPriceRepository.findAll();
    }

    @Override
    public List<LlmPrice> getPrices(String configName) {
        return llmPriceRepository.findByConfigName(configName);
    }

    @Override
    public Optional<LlmPrice> findPrice(LlmPriceId id) {
        return llmPriceRepository.findById(id);
    }

    @Override
    public LlmPrice save(LlmPrice price) {
        LlmConfig config = llmConfigRepository.findByName(price.configName())
                .orElseThrow(() -> new IllegalArgumentException(
                        "There is no LLM config named '" + price.configName() + "' to price"));
        LlmPrice.requireModel(price.model());
        if (config.isAlias()) {
            throw new IllegalArgumentException("'" + config.name() + "' is an alias: it uses the prices of '"
                    + config.delegatesTo() + "', its target. Set the price there.");
        }
        List<LlmPrice> clashes = new LlmPriceList(llmPriceRepository.findByConfigName(price.configName())).overlapping(price);
        if (!clashes.isEmpty()) {
            throw new IllegalArgumentException("The period " + price.period()
                    + " overlaps " + clashes.stream().map(LlmPrice::period)
                    .collect(Collectors.joining(", ")) + " of " + price.model() + " on '" + price.configName()
                    + "'. Periods of one model must not overlap — end the earlier one on the day the next starts.");
        }
        llmPriceRepository.save(price);
        return price;
    }

    @Override
    public void delete(LlmPriceId id) {
        llmPriceRepository.deleteById(id);
    }
}

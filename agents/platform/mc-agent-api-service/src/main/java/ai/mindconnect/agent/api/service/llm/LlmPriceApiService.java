package ai.mindconnect.agent.api.service.llm;

import java.util.List;

import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;

/**
 * The prices of an LLM config: what its usage is costed with. A price belongs to the config it is reached
 * through, so one of another config is not found there; the price service keeps the periods of one model apart
 * and decides who may change them.
 */
public final class LlmPriceApiService {

    private final LlmConfigService llmConfigService;
    private final LlmPriceService llmPriceService;

    public LlmPriceApiService(LlmConfigService llmConfigService, LlmPriceService llmPriceService) {
        this.llmConfigService = llmConfigService;
        this.llmPriceService = llmPriceService;
    }

    public List<LlmPriceView> getPrices(LlmConfigId configId) {
        return llmPriceService.getPrices(config(configId).name()).stream().map(LlmPriceView::of).toList();
    }

    public LlmPriceView getPrice(LlmConfigId configId, String priceId) {
        return LlmPriceView.of(stored(config(configId), priceId));
    }

    public LlmPriceView create(LlmConfigId configId, LlmPriceView price) {
        return LlmPriceView.of(llmPriceService.save(price.toPrice(LlmPriceId.random(), config(configId).name())));
    }

    public LlmPriceView update(LlmConfigId configId, String priceId, LlmPriceView price) {
        LlmConfig config = config(configId);
        return LlmPriceView.of(llmPriceService.save(price.toPrice(stored(config, priceId).id(), config.name())));
    }

    public void delete(LlmConfigId configId, String priceId) {
        llmPriceService.delete(stored(config(configId), priceId).id());
    }

    private LlmPrice stored(LlmConfig config, String priceId) {
        return llmPriceService.findPrice(LlmPriceId.of(priceId))
                .filter(price -> price.configName().equals(config.name()))
                .orElseThrow(() -> new NotFoundException(
                        "The LLM config " + config.name() + " has no price " + priceId));
    }

    private LlmConfig config(LlmConfigId configId) {
        return llmConfigService.findConfig(configId)
                .orElseThrow(() -> new NotFoundException("There is no LLM config " + configId.value()));
    }
}

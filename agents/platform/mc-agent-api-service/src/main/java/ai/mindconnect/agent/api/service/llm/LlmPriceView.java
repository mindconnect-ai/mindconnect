package ai.mindconnect.agent.api.service.llm;

import java.math.BigDecimal;
import java.time.LocalDate;

import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;

/**
 * What a model of an LLM config costs in a period, read and written in one shape: per million tokens, from
 * {@code validFrom} up to but not including {@code validTo}, open-ended without one. {@code id} is the store's and
 * ignored in a body; {@code currency} is USD when left out.
 */
public record LlmPriceView(String id, String model, LocalDate validFrom, LocalDate validTo, String currency,
                           BigDecimal inputPerMillion, BigDecimal outputPerMillion,
                           BigDecimal cachedInputPerMillion) {

    static LlmPriceView of(LlmPrice price) {
        return new LlmPriceView(price.id().value(), price.model(), price.validFrom(), price.validTo(),
                price.currency(), price.inputPerMillion(), price.outputPerMillion(), price.cachedInputPerMillion());
    }

    LlmPrice toPrice(LlmPriceId priceId, String configName) {
        return new LlmPrice(priceId, configName, LlmPrice.requireModel(model), validFrom, validTo, currency,
                inputPerMillion, outputPerMillion, cachedInputPerMillion);
    }
}

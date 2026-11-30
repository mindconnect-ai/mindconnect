package ai.mindconnect.llm.service;

import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.gateway.service.LlmCostService;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmCost;
import ai.mindconnect.llm.management.api.domain.LlmPrice;
import ai.mindconnect.llm.management.api.domain.LlmUsage;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LlmCostServiceTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");

    private final InMemoryLlmConfigRepository configs = InMemoryLlmConfigRepository.of(
            concrete("openai", "gpt-5-mini"), concrete("claude", "claude-sonnet-4-6"),
            LlmConfig.alias("default", "openai"), LlmConfig.alias("broken", "gone"));
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(LlmScopeSupplier.local());
    private final LlmCostService service = new LlmCostService(prices, configs);

    {
        prices.save(LlmPrice.of("openai", "gpt-5-mini", LocalDate.parse("2026-01-01"))
                .inputPerMillion(new BigDecimal("1")).cachedInputPerMillion(new BigDecimal("0.1"))
                .outputPerMillion(new BigDecimal("2")).build());
        prices.save(LlmPrice.of("claude", "claude-sonnet-4-6", LocalDate.parse("2026-01-01")).currency("EUR")
                .inputPerMillion(new BigDecimal("3")).outputPerMillion(new BigDecimal("15")).build());
    }

    private static LlmConfig concrete(String name, String model) {
        return LlmConfig.builder().name(name).provider(StandardLlmModelProvider.OPENAI).model(model).apiKey("k").build();
    }

    @Test
    void a_usage_through_an_alias_is_priced_by_the_config_it_points_at() {
        LlmCost cost = service.cost(List.of(new LlmUsage("default", "gpt-5-mini", DAY, 1_000_000, 0, 0)));

        assertThat(cost.amountByCurrency()).containsOnlyKeys("USD");
        assertThat(cost.amountByCurrency().get("USD")).isEqualByComparingTo("1");
        assertThat(cost.isComplete()).isTrue();
    }

    @Test
    void cached_input_is_charged_at_the_cached_rate_or_at_the_input_rate_where_the_price_has_none() {
        LlmCost cost = service.cost(List.of(
                new LlmUsage("openai", "gpt-5-mini", DAY, 1_000_000, 500_000, 0),
                new LlmUsage("claude", "claude-sonnet-4-6", DAY, 1_000_000, 500_000, 0)));

        assertThat(cost.amountByCurrency().get("USD")).as("500k at 1 + 500k at 0.1").isEqualByComparingTo("0.55");
        assertThat(cost.amountByCurrency().get("EUR")).as("1M at 3").isEqualByComparingTo("3");
    }

    @Test
    void a_model_or_day_without_a_price_and_a_broken_alias_stay_unpriced() {
        LlmUsage otherModel = new LlmUsage("openai", "gpt-5", DAY, 1_000, 0, 10);
        LlmUsage beforeThePrice = new LlmUsage("openai", "gpt-5-mini", LocalDate.parse("2025-12-31"), 1_000, 0, 10);
        LlmUsage broken = new LlmUsage("broken", "gpt-5-mini", DAY, 1_000, 0, 10);

        LlmCost cost = service.cost(List.of(otherModel, beforeThePrice, broken));

        assertThat(cost.amountByCurrency()).isEmpty();
        assertThat(cost.unpriced()).containsExactly(otherModel, beforeThePrice, broken);
    }

    @Test
    void each_usage_is_priced_on_its_own_in_the_order_given() {
        List<LlmCost> costs = service.costOfEach(List.of(
                new LlmUsage("claude", "claude-sonnet-4-6", DAY, 0, 0, 1_000_000),
                new LlmUsage("default", "gpt-5-mini", DAY, 0, 0, 1_000_000),
                new LlmUsage("openai", "gpt-5", DAY, 0, 0, 1_000_000)));

        assertThat(costs.get(0).amountByCurrency().get("EUR")).isEqualByComparingTo("15");
        assertThat(costs.get(1).amountByCurrency().get("USD")).isEqualByComparingTo("2");
        assertThat(costs.get(2).isComplete()).isFalse();
    }
}

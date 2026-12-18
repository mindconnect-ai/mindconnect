package ai.mindconnect.llm.management.service;

import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmCost;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmUsage;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultLlmCostServiceTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");

    private final InMemoryLlmConfigRepository configs = InMemoryLlmConfigRepository.of(
            concrete("openai", "gpt-5-mini"), concrete("claude", "claude-sonnet-4-6"),
            LlmConfig.alias("default", "openai"), LlmConfig.alias("broken", "gone"));
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());
    private final LlmCostService service = new DefaultLlmCostService(prices, configs);

    {
        prices.save(LlmPrice.of("openai", "gpt-5-mini", LocalDate.parse("2026-01-01"),
                new BigDecimal("1"), new BigDecimal("2")).withCachedInputPerMillion(new BigDecimal("0.1")));
        prices.save(LlmPrice.of("claude", "claude-sonnet-4-6", LocalDate.parse("2026-01-01"),
                new BigDecimal("3"), new BigDecimal("15")).withCurrency("EUR"));
    }

    private static LlmConfig concrete(String name, String model) {
        return LlmConfig.of(name, StandardLlmModelProvider.OPENAI, model).withApiKey("k");
    }

    @Test
    void a_usage_through_an_alias_is_priced_by_the_config_it_points_at() {
        LlmCost cost = service.getCost(List.of(new LlmUsage("default", "gpt-5-mini", DAY, 1_000_000, 0, 0)));

        assertThat(cost.amountByCurrency()).containsOnlyKeys("USD");
        assertThat(cost.amountByCurrency().get("USD")).isEqualByComparingTo("1");
        assertThat(cost.isComplete()).isTrue();
    }

    @Test
    void cached_input_is_charged_at_the_cached_rate_or_at_the_input_rate_where_the_price_has_none() {
        LlmCost cost = service.getCost(List.of(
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

        LlmCost cost = service.getCost(List.of(otherModel, beforeThePrice, broken));

        assertThat(cost.amountByCurrency()).isEmpty();
        assertThat(cost.unpriced()).containsExactly(otherModel, beforeThePrice, broken);
    }

    @Test
    void each_usage_is_priced_on_its_own_in_the_order_given() {
        List<LlmCost> costs = service.getCosts(List.of(
                new LlmUsage("claude", "claude-sonnet-4-6", DAY, 0, 0, 1_000_000),
                new LlmUsage("default", "gpt-5-mini", DAY, 0, 0, 1_000_000),
                new LlmUsage("openai", "gpt-5", DAY, 0, 0, 1_000_000)));

        assertThat(costs.get(0).amountByCurrency().get("EUR")).isEqualByComparingTo("15");
        assertThat(costs.get(1).amountByCurrency().get("USD")).isEqualByComparingTo("2");
        assertThat(costs.get(2).isComplete()).isFalse();
    }
}

package ai.mindconnect.llm.management.api.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class LlmPriceListCostTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");

    private final LlmPriceList prices = new LlmPriceList(List.of(
            LlmPrice.of("fast", "gpt-5-mini", LocalDate.parse("2026-01-01"))
                    .inputPerMillion(new BigDecimal("0.25")).outputPerMillion(new BigDecimal("2")).build(),
            LlmPrice.of("strong", "claude-sonnet-4-6", LocalDate.parse("2026-01-01")).currency("EUR")
                    .inputPerMillion(new BigDecimal("3")).outputPerMillion(new BigDecimal("15")).build()));

    @Test
    void each_usage_is_priced_by_its_model_and_summed_per_currency() {
        LlmCost cost = prices.cost(List.of(
                new LlmUsage("fast", "gpt-5-mini", DAY, 1_000_000, 0, 100_000),
                new LlmUsage("fast", "gpt-5-mini", DAY, 1_000_000, 0, 0),
                new LlmUsage("strong", "claude-sonnet-4-6", DAY, 100_000, 0, 10_000)));

        assertThat(cost.amountByCurrency().get("USD")).isEqualByComparingTo("0.70");
        assertThat(cost.amountByCurrency().get("EUR")).isEqualByComparingTo("0.45");
        assertThat(cost.isComplete()).isTrue();
    }

    @Test
    void a_model_without_a_price_and_a_usage_of_unknown_model_or_day_are_unpriced() {
        LlmUsage otherModel = new LlmUsage("fast", "gpt-5", DAY, 1_000, 0, 10);
        LlmUsage unknownModel = new LlmUsage(null, null, DAY, 1_000, 0, 10);
        LlmUsage unknownDay = new LlmUsage("fast", "gpt-5-mini", null, 1_000, 0, 10);
        LlmUsage beforeThePrice = new LlmUsage("fast", "gpt-5-mini", LocalDate.parse("2025-12-31"), 1_000, 0, 10);

        LlmCost cost = prices.cost(List.of(otherModel, unknownModel, unknownDay, beforeThePrice));

        assertThat(cost.amountByCurrency()).isEmpty();
        assertThat(cost.unpriced()).containsExactly(otherModel, unknownModel, unknownDay, beforeThePrice);
        assertThat(cost.isComplete()).isFalse();
    }

    @Test
    void cached_input_is_charged_at_the_cached_rate_where_the_price_has_one_and_at_the_input_rate_otherwise() {
        LlmPriceList withCachedRate = new LlmPriceList(List.of(
                LlmPrice.of("fast", "gpt-5-mini", LocalDate.parse("2026-01-01")).inputPerMillion(new BigDecimal("1"))
                        .cachedInputPerMillion(new BigDecimal("0.1")).outputPerMillion(new BigDecimal("2")).build(),
                LlmPrice.of("strong", "claude-sonnet-4-6", LocalDate.parse("2026-01-01")).currency("EUR")
                        .inputPerMillion(new BigDecimal("3")).outputPerMillion(new BigDecimal("15")).build()));

        LlmCost cost = withCachedRate.cost(List.of(
                new LlmUsage("fast", "gpt-5-mini", DAY, 1_000_000, 800_000, 0),
                new LlmUsage("strong", "claude-sonnet-4-6", DAY, 1_000_000, 800_000, 0)));

        assertThat(cost.amountByCurrency().get("USD")).as("200k at 1 + 800k at 0.1").isEqualByComparingTo("0.28");
        assertThat(cost.amountByCurrency().get("EUR")).as("all of it at the input rate").isEqualByComparingTo("3");
    }
}

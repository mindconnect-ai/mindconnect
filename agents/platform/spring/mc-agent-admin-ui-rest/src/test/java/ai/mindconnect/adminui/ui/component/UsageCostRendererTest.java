package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.llm.management.api.domain.LlmCost;
import ai.mindconnect.llm.management.api.domain.LlmUsage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tokens and costs as the screens say them: shares only where there are any, amounts to four
 * decimals per currency, and a gap in the prices never hidden behind a sum that looks complete.
 */
class UsageCostRendererTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");

    @Test
    void the_cached_and_reasoning_shares_are_named_only_where_there_are_any() {
        assertThat(UsageCostRenderer.tokens(new Usage(1200, 80, 300, 20)))
                .isEqualTo("1200 input (300 cached), 80 output (20 reasoning)");
        assertThat(UsageCostRenderer.tokens(Usage.of(1200, 80))).isEqualTo("1200 input, 80 output");
        assertThat(UsageCostRenderer.tokens(Usage.ZERO)).isEqualTo("none");
    }

    @Test
    void each_currency_is_rounded_to_four_decimals_on_its_own() {
        LlmCost cost = new LlmCost(Map.of("USD", new BigDecimal("0.012345"), "EUR", new BigDecimal("2")), List.of());

        assertThat(UsageCostRenderer.cost(cost)).isEqualTo("2.0000 EUR + 0.0123 USD");
    }

    @Test
    void an_unpriced_model_shows_the_priced_part_and_names_what_has_no_price() {
        LlmCost cost = new LlmCost(Map.of("USD", new BigDecimal("0.0123")),
                List.of(new LlmUsage("openai", "gpt-5", DAY, 1000, 0, 10)));

        assertThat(UsageCostRenderer.cost(cost))
                .isEqualTo("0.0123 USD + unknown (no price for openai/gpt-5 on 2026-11-30)");
        assertThat(UsageCostRenderer.costCell(cost)).isEqualTo("0.0123 USD + unknown");
    }

    @Test
    void a_usage_that_names_no_model_is_said_to_be_unknown() {
        LlmCost cost = new LlmCost(Map.of(), List.of(new LlmUsage(null, null, null, 5, 0, 5)));

        assertThat(UsageCostRenderer.cost(cost))
                .isEqualTo("unknown (no price for an unknown config/an unknown model)");
        assertThat(UsageCostRenderer.costCell(cost)).isEqualTo("unknown");
    }

    @Test
    void nothing_to_price_is_a_dash() {
        LlmCost nothing = new LlmCost(Map.of(), List.of());

        assertThat(UsageCostRenderer.cost(nothing)).isEqualTo("–");
        assertThat(UsageCostRenderer.costCell(nothing)).isEqualTo("–");
    }
}

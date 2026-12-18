package ai.mindconnect.llm.management.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LlmCostTextTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");

    @Test
    void each_currency_is_rounded_to_four_decimals_on_its_own() {
        LlmCost cost = new LlmCost(Map.of("USD", new BigDecimal("0.012345"), "EUR", new BigDecimal("2")), List.of());

        assertThat(LlmCostText.of(cost)).isEqualTo("2.0000 EUR + 0.0123 USD");
    }

    @Test
    void an_unpriced_model_shows_the_priced_part_and_names_what_has_no_price_once() {
        LlmCost cost = new LlmCost(Map.of("USD", new BigDecimal("0.0123")),
                List.of(new LlmUsage("openai", "gpt-5", DAY, 1000, 0, 10),
                        new LlmUsage("openai", "gpt-5", DAY, 7, 0, 1)));

        assertThat(LlmCostText.of(cost))
                .isEqualTo("0.0123 USD + unknown (no price for openai/gpt-5 on 2026-11-30)");
        assertThat(LlmCostText.cell(cost)).isEqualTo("0.0123 USD + unknown");
    }

    @Test
    void a_usage_that_names_no_model_is_said_to_be_unknown() {
        LlmCost cost = new LlmCost(Map.of(), List.of(new LlmUsage(null, null, null, 5, 0, 5)));

        assertThat(LlmCostText.of(cost))
                .isEqualTo("unknown (no price for an unknown config/an unknown model)");
        assertThat(LlmCostText.cell(cost)).isEqualTo("unknown");
    }

    @Test
    void nothing_to_price_is_a_dash() {
        LlmCost nothing = new LlmCost(Map.of(), List.of());

        assertThat(LlmCostText.of(nothing)).isEqualTo("–");
        assertThat(LlmCostText.cell(nothing)).isEqualTo("–");
    }
}

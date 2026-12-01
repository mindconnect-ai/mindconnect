package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.agent.loop.domain.Usage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Tokens as the screens say them: shares only where there are any. */
class UsageCostRendererTest {

    @Test
    void the_cached_and_reasoning_shares_are_named_only_where_there_are_any() {
        assertThat(UsageCostRenderer.tokens(new Usage(1200, 80, 300, 20)))
                .isEqualTo("1200 input (300 cached), 80 output (20 reasoning)");
        assertThat(UsageCostRenderer.tokens(Usage.of(1200, 80))).isEqualTo("1200 input, 80 output");
        assertThat(UsageCostRenderer.tokens(Usage.ZERO)).isEqualTo("none");
    }
}

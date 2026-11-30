package ai.mindconnect.agent.plugin.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.api.domain.SessionUsage;
import ai.mindconnect.llm.management.api.domain.LlmUsage;

class SessionUsageMapperTest {

    @Test
    void each_model_and_day_becomes_one_usage_with_its_cached_input() {
        LocalDate day = LocalDate.parse("2026-11-30");
        SessionUsage usage = new SessionUsage(new Usage(1100, 110, 800, 40), List.of(
                new SessionUsage.ModelUsage("default", "gpt-5-mini", day, new Usage(1000, 100, 800, 40)),
                new SessionUsage.ModelUsage(null, null, null, Usage.of(100, 10))));

        assertThat(SessionUsageMapper.llmUsages(usage)).containsExactly(
                new LlmUsage("default", "gpt-5-mini", day, 1000, 800, 100),
                new LlmUsage(null, null, null, 100, 0, 10));
    }
}

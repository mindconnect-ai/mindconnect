package ai.mindconnect.agent.session.api.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;

class SessionUsageTest {

    private static final Instant MORNING = Instant.parse("2026-11-30T08:00:00Z");

    @Test
    void the_calls_of_one_model_on_one_day_are_one_entry_and_messages_without_usage_add_nothing() {
        SessionUsage usage = SessionUsage.of(List.of(
                stored(TurnMessage.user("Hi"), MORNING),
                stored(TurnMessage.assistant("A").withUsage(Usage.of(100, 10)).withModel("fast", "gpt-5-mini"), MORNING),
                stored(TurnMessage.assistant("B").withUsage(Usage.of(50, 5)).withModel("fast", "gpt-5-mini"),
                        MORNING.plusSeconds(60))));

        assertThat(usage.total()).isEqualTo(Usage.of(150, 15));
        assertThat(usage.byModel()).containsExactly(new SessionUsage.ModelUsage("fast", "gpt-5-mini",
                LocalDate.parse("2026-11-30"), Usage.of(150, 15)));
    }

    @Test
    void a_message_written_before_messages_named_their_model_counts_as_model_unknown() {
        SessionUsage usage = SessionUsage.of(List.of(
                stored(TurnMessage.assistant("Old").with("inputTokens", 7).with("outputTokens", 1), null)));

        assertThat(usage.byModel()).containsExactly(new SessionUsage.ModelUsage(null, null, null, Usage.of(7, 1)));
    }

    @Test
    void two_usages_counted_together_add_up_per_model() {
        SessionUsage fast = SessionUsage.of(List.of(
                stored(TurnMessage.assistant("A").withUsage(Usage.of(100, 10)).withModel("fast", "m"), MORNING)));
        SessionUsage small = SessionUsage.of(List.of(
                stored(TurnMessage.assistant("B").withUsage(Usage.of(20, 2)).withModel("small", "s"), MORNING)));

        SessionUsage both = fast.plus(small).plus(fast);

        assertThat(both.total()).isEqualTo(Usage.of(220, 22));
        assertThat(both.byModel()).extracting(SessionUsage.ModelUsage::llmConfigName, SessionUsage.ModelUsage::usage)
                .containsExactly(tuple("fast", Usage.of(200, 20)),
                        tuple("small", Usage.of(20, 2)));
    }

    @Test
    void the_cached_and_the_reasoning_share_add_up_with_the_totals() {
        SessionUsage usage = SessionUsage.of(List.of(
                stored(TurnMessage.assistant("A").withUsage(new Usage(1000, 100, 800, 40)).withModel("fast", "m"), MORNING),
                stored(TurnMessage.assistant("B").withUsage(Usage.of(500, 50)).withModel("fast", "m"), MORNING)));

        assertThat(usage.total()).isEqualTo(new Usage(1500, 150, 800, 40));
        assertThat(usage.byModel()).extracting(SessionUsage.ModelUsage::usage)
                .containsExactly(new Usage(1500, 150, 800, 40));
    }

    private static StoredMessage stored(TurnMessage message, Instant at) {
        return new StoredMessage(message, 1, at);
    }
}

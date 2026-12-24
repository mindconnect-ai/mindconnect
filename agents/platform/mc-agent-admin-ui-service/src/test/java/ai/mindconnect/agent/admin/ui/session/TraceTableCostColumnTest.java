package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.api.service.usage.SessionCostService;
import ai.mindconnect.agent.admin.service.SessionServiceStub;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.ui.model.UiRow;
import ai.mindconnect.ui.model.UiTable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Each call in the traces table says what it cost: priced by its config, model and the UTC day it
 * started, its cached prompt tokens at the cached rate; "unknown" where no price covers it, and a
 * dash where there was nothing to price.
 */
class TraceTableCostColumnTest {

    private static final SessionId SESSION = SessionId.of("11111111-1111-1111-1111-111111111111");

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());

    @Test
    void each_call_is_priced_by_its_config_model_and_day() {
        configs.save(LlmConfig.of("claude", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-5").withApiKey("key"));
        // From 2026-11-30 (UTC) on, so a call late on the 29th in UTC is not covered.
        prices.save(new LlmPrice(LlmPriceId.random(), "claude", "claude-sonnet-5", LocalDate.parse("2026-11-30"),
                null, "USD", new BigDecimal("3"), new BigDecimal("15"), new BigDecimal("0.30")));
        var costs = new SessionCostService(new SessionServiceStub(),
                new ai.mindconnect.llm.management.service.DefaultLlmCostService(prices, configs));
        List<LlmCallTrace> calls = List.of(
                // 800k at 3 + 200k cached at 0.30 + 100k out at 15 = 3.96 USD
                call("priced", Instant.parse("2026-11-30T00:30:00Z"), "claude", "claude-sonnet-5",
                        1_000_000, 100_000, 200_000),
                call("day-before", Instant.parse("2026-11-29T23:59:00Z"), "claude", "claude-sonnet-5", 1000, 10, 0),
                call("other-model", Instant.parse("2026-11-30T10:00:00Z"), "openai", "gpt-5", 1000, 10, 0),
                call("no-tokens", Instant.parse("2026-11-30T11:00:00Z"), "claude", "claude-sonnet-5", 0, 0, 0),
                call("no-model", Instant.parse("2026-11-30T12:00:00Z"), "claude", null, 1000, 10, 0));

        UiTable table = new TraceTableComponent(SESSION, calls).costs(costs.costOfCalls(calls)).render();

        Map<Object, Object> costById = table.getRows().stream().map(UiRow::getData)
                .collect(Collectors.toMap(row -> row.get("id"), row -> row.get("cost")));
        assertThat(costById).containsEntry("priced", "3.9600 USD")
                .containsEntry("day-before", "unknown")
                .containsEntry("other-model", "unknown")
                .containsEntry("no-tokens", "–")
                .containsEntry("no-model", "–");
    }

    @Test
    void a_table_given_no_costs_shows_a_dash() {
        var calls = List.of(call("t1", Instant.parse("2026-11-30T10:00:00Z"), "claude", "claude-sonnet-5", 10, 1, 0));

        UiTable table = new TraceTableComponent(SESSION, calls).render();

        assertThat(table.getRows().get(0).getData()).containsEntry("cost", "–");
    }

    private static LlmCallTrace call(String id, Instant at, String config, String model, int in, int out,
                                     int cached) {
        return new LlmCallTrace(TraceId.of(id), new TraceContext(SESSION, TurnId.of("turn"), null, 0, "Scout"), at, 1200,
                config, model, in, out, cached, 0, "STOP", "{}", List.of(), null, null, null);
    }
}

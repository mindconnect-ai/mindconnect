package ai.mindconnect.agent.admin.ui.session;

import java.util.Optional;

import ai.mindconnect.agent.api.service.usage.SessionCost;
import ai.mindconnect.agent.api.service.usage.SessionCostService;
import ai.mindconnect.agent.admin.service.SessionServiceStub;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.SessionUsage.ModelUsage;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiSection;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a session used and cost, as its dialog shows it: priced at the stored rates — cached input
 * at the cached one — with the sessions under it, a model without a price as "unknown" beside the
 * priced part, and one row per config, model and day behind a fold.
 */
class SessionUsageComponentTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-30");
    private static final SessionId PARENT = SessionId.of("11111111-1111-1111-1111-111111111111");
    private static final SessionId IDLE = SessionId.of("22222222-2222-2222-2222-222222222222");

    /** 800k uncached input at 3, 200k cached at 0.30 and 100k output at 15 USD per million: 3.96 USD. */
    private static final ModelUsage CLAUDE = new ModelUsage("claude", "claude-sonnet-5", DAY,
            new Usage(1_000_000, 100_000, 200_000, 20_000));
    private static final ModelUsage GPT = new ModelUsage("openai", "gpt-5", DAY, Usage.of(1000, 10));

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());
    private SessionCostService service;

    @BeforeEach
    void setUp() {
        configs.save(LlmConfig.of("claude", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-5").withApiKey("key"));
        prices.save(new LlmPrice(LlmPriceId.random(), "claude", "claude-sonnet-5", LocalDate.parse("2026-01-01"),
                null, "USD", new BigDecimal("3"), new BigDecimal("15"), new BigDecimal("0.30")));
        var sessionService = new SessionServiceStub()
                .session(PARENT, usage(CLAUDE).plus(usage(GPT)))
                .session(IDLE, SessionUsage.NONE);
        service = new SessionCostService(sessionService, new ai.mindconnect.llm.management.service.DefaultLlmCostService(prices,
                configs));
    }

    @Test
    void a_session_is_counted_and_priced_with_the_sessions_under_it() {
        SessionCost cost = service.costOf(PARENT).orElseThrow();

        assertThat(field(render(cost), "tokens"))
                .isEqualTo("1001000 input (200000 cached), 100010 output (20000 reasoning)");
        assertThat(cost.usage().byModel()).containsExactly(CLAUDE, GPT);
    }

    @Test
    void a_model_without_a_price_shows_the_priced_part_and_names_what_has_none() {
        UiStack shown = render(service.costOf(PARENT).orElseThrow());

        assertThat(field(shown, "cost"))
                .isEqualTo("3.9600 USD + unknown (no price for openai/gpt-5 on 2026-11-30)");
    }

    @Test
    void a_fully_priced_session_shows_its_amount_alone() {
        UiStack shown = render(service.costOf(usage(CLAUDE)));

        assertThat(field(shown, "cost")).isEqualTo("3.9600 USD");
    }

    @Test
    void the_breakdown_has_a_row_per_config_model_and_day_with_its_tokens_and_cost() throws Exception {
        UiStack shown = render(service.costOf(PARENT).orElseThrow());

        UiSection fold = (UiSection) shown.getChildren().get(1);
        assertThat(new ObjectMapper().writeValueAsString(fold)).contains("Per model (2)");
        UiTable table = (UiTable) fold.getSections().get(0).getContent();
        assertThat(table.getRows()).hasSize(2);
        Map<String, Object> claude = table.getRows().get(0).getData();
        assertThat(claude).containsEntry("config", "claude").containsEntry("model", "claude-sonnet-5")
                .containsEntry("day", "2026-11-30").containsEntry("input", 1_000_000L)
                .containsEntry("cached", 200_000L).containsEntry("output", 100_000L)
                .containsEntry("reasoning", 20_000L).containsEntry("cost", "3.9600 USD");
        assertThat(table.getRows().get(1).getData()).containsEntry("model", "gpt-5").containsEntry("cost", "unknown");
    }

    @Test
    void a_session_that_used_nothing_says_none_and_has_no_breakdown() {
        UiStack shown = render(service.costOf(IDLE).orElseThrow());

        assertThat(field(shown, "tokens")).isEqualTo("none");
        assertThat(field(shown, "cost")).isEqualTo("–");
        assertThat(shown.getChildren()).hasSize(1);
    }

    @Test
    void the_sessions_of_an_agent_are_counted_together_each_with_its_child_sessions() {
        SessionCost cost = service.costOf(List.of(managed(PARENT), managed(IDLE),
                managed(SessionId.of("33333333-3333-3333-3333-333333333333"))));

        assertThat(cost.usage()).isEqualTo(usage(CLAUDE).plus(usage(GPT)));
    }

    @Test
    void no_such_session_has_no_cost() {
        assertThat(service.costOf(SessionId.of("44444444-4444-4444-4444-444444444444"))).isEmpty();
    }

    private static SessionUsage usage(ModelUsage entry) {
        return new SessionUsage(entry.usage(), List.of(entry));
    }

    private static ManagedSession managed(SessionId id) {
        return new ManagedSession(id, UserId.of("u"), Optional.empty(), Optional.empty(), Optional.empty(), null, null, null,
                Instant.EPOCH, Map.of());
    }

    private static UiStack render(SessionCost cost) {
        return (UiStack) new SessionUsageComponent("usage", "This session", cost).render();
    }

    private static Object field(UiStack shown, String name) {
        UiDetail summary = (UiDetail) shown.getChildren().get(0);
        return summary.getFields().stream().filter(f -> name.equals(f.getId())).map(UiField::getValue)
                .findFirst().orElseThrow();
    }
}

package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.adminui.ui.component.LlmPricingComponent;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.gateway.service.LlmPriceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Pricing section of an LLM config: it shows under the config, saves a
 * period through its own form, says why a period is refused, and follows its
 * config through a rename and a delete.
 */
class LlmPriceUiControllerTest {

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(LlmScopeSupplier.local());
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(LlmScopeSupplier.local());
    private final LlmPriceService service = new LlmPriceService(prices, configs);
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-24T10:00:00Z"), ZoneOffset.UTC);
    private final LlmPriceUiController controller = new LlmPriceUiController(configs, service, clock,
            EnvVarResolver.none());
    private final LlmConfigUiController configController = new LlmConfigUiController(configs,
            new ai.mindconnect.llm.gateway.service.LlmConfigService(configs, service), EncryptionHelper.noEncryption(),
            new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(EnvVarResolver.class),
            new OkHttpClient(), new ObjectMapper(),
            new org.springframework.beans.factory.support.StaticListableBeanFactory()
                    .getBeanProvider(ai.mindconnect.plugin.PluginRegistry.class));

    private LlmConfig claude;
    private LlmConfig alias;

    @BeforeEach
    void setUp() {
        claude = LlmConfig.builder()
                .name("claude")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-sonnet-5")
                .apiKey("key")
                .build();
        alias = LlmConfig.alias("default", "claude");
        configs.save(claude);
        configs.save(alias);
    }

    @Test
    void theDetailAndEditPagesShowThePricingSectionUnderTheConfig() throws Exception {
        String detail = json(configController.detail(claude.id().value()).getBody());
        assertThat(detail).contains("llm-config-detail-" + claude.id().value())
                .contains(LlmPricingComponent.TABLE_ID).contains("Add price…")
                .contains("/admin/api/llm-configs/" + claude.id().value() + "/prices/new");
        assertThat(detail.indexOf("llm-config-detail-")).isLessThan(detail.indexOf(LlmPricingComponent.TABLE_ID));

        String edit = json(configController.editForm(claude.id().value()).getBody());
        assertThat(edit).contains("Edit LLM Config: claude").contains(LlmPricingComponent.TABLE_ID);
    }

    @Test
    void anAliasSaysWhoPricesIt() throws Exception {
        String detail = json(configController.detail(alias.id().value()).getBody());

        assertThat(detail).contains("Priced by claude").doesNotContain("Add price…");
    }

    @Test
    void addingAPeriodSavesItAndReplacesTheTable() throws Exception {
        String dialog = json(controller.newPrice(claude.id().value()).getBody());
        assertThat(dialog).contains(LlmPricingComponent.DIALOG_ID).contains("\"2026-09-24\"")
                .contains("inputPerMillion").contains("cachedInputPerMillion");

        String saved = json(controller.create(claude.id().value(), form("2026-01-01", "", "usd", "3", "15", "0,30"))
                .getBody());

        assertThat(prices.findByConfigName("claude")).singleElement().satisfies(p -> {
            assertThat(p.validFrom()).isEqualTo(LocalDate.parse("2026-01-01"));
            assertThat(p.validTo()).isNull();
            assertThat(p.currency()).isEqualTo("USD");
            assertThat(p.inputPerMillion()).isEqualByComparingTo("3");
            assertThat(p.cachedInputPerMillion()).isEqualByComparingTo("0.30");
        });
        assertThat(saved).contains(LlmPricingComponent.TABLE_ID).contains("current").contains("Price added");
    }

    @Test
    void an_empty_cached_input_rate_is_saved_as_none_and_shown_as_priced_as_input() throws Exception {
        String saved = json(controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""))
                .getBody());

        assertThat(prices.findByConfigName("claude")).singleElement()
                .satisfies(p -> assertThat(p.cachedInputPerMillion()).isNull());
        assertThat(saved).contains("as input");
    }

    @Test
    void the_note_under_the_prices_says_where_costs_are_shown() throws Exception {
        String section = json(controller.section(claude.id().value()).getBody());

        assertThat(section).contains("Sessions tab").contains("Traces").doesNotContain("Usage reports");
    }

    @Test
    void anOverlapKeepsTheDialogOpenWithTheReasonAndWhatWasTyped() throws Exception {
        controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""));

        String refused = json(controller.create(claude.id().value(),
                form("2026-06-01", "2026-12-01", "USD", "2", "10", "")).getBody());

        assertThat(refused).contains(LlmPricingComponent.DIALOG_ID).contains("must not overlap")
                .contains("2026-06-01").contains("\"2\"");
        assertThat(prices.findAll()).hasSize(1);
    }

    @Test
    void aPriceForAnAliasIsRefused() throws Exception {
        String refused = json(controller.create(alias.id().value(), form("2026-01-01", "", "USD", "3", "15", ""))
                .getBody());

        assertThat(refused).contains("is an alias").contains("uses the prices of 'claude'");
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void aNumberThatIsNoneIsSaidSo() throws Exception {
        String refused = json(controller.create(claude.id().value(), form("2026-01-01", "", "USD", "three", "15", ""))
                .getBody());

        assertThat(refused).contains("Input price is not a number");
    }

    @Test
    void editingAndRemovingAPeriod() throws Exception {
        controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""));
        LlmPrice stored = prices.findAll().get(0);

        String dialog = json(controller.edit(claude.id().value(), stored.id().value()).getBody());
        assertThat(dialog).contains("Edit price: claude").contains("\"3\"");

        controller.update(claude.id().value(), stored.id().value(), form("2026-01-01", "2026-07-01", "USD", "2.5", "12", ""));
        assertThat(prices.findById(stored.id()).orElseThrow().validTo()).isEqualTo(LocalDate.parse("2026-07-01"));
        assertThat(prices.findById(stored.id()).orElseThrow().inputPerMillion()).isEqualByComparingTo("2.5");

        String removed = json(controller.remove(claude.id().value(), stored.id().value()).getBody());
        assertThat(removed).contains("Price removed");
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void aRenamedConfigKeepsItsPricesAndADeletedOneTakesThemAlong() {
        controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""));
        Map<String, Object> rename = new HashMap<>(Map.of("name", "claude-5", "provider", "ANTHROPIC",
                "model", "claude-sonnet-5", "apiKey", "••••••••"));

        configController.update(claude.id().value(), rename);
        assertThat(prices.findByConfigName("claude")).isEmpty();
        assertThat(prices.findByConfigName("claude-5")).hasSize(1);

        configController.delete(claude.id().value());
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void theDialogIsPrefilledWithTheModelTheConfigServesNow() throws Exception {
        String dialog = json(controller.newPrice(claude.id().value()).getBody());

        assertThat(fieldValue(dialog, "model")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void aPlaceholderModelIsPrefilledAsTheServerResolvesIt() throws Exception {
        LlmConfig openai = LlmConfig.builder()
                .name("openai-default")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("${OPENAI_MODEL:gpt-5.4-mini}")
                .baseUrl("http://localhost:1234")
                .build();
        configs.save(openai);
        LlmPriceUiController withVariable = new LlmPriceUiController(configs, service, clock,
                EnvVarResolver.of(Map.of("OPENAI_MODEL", "bonsai-27b")));

        assertThat(fieldValue(json(withVariable.newPrice(openai.id().value()).getBody()), "model"))
                .isEqualTo("bonsai-27b");
        assertThat(fieldValue(json(controller.newPrice(openai.id().value()).getBody()), "model"))
                .isEqualTo("gpt-5.4-mini");
        assertThat(json(withVariable.section(openai.id().value()).getBody())).contains("it serves bonsai-27b now");
    }

    @Test
    void aPlaceholderNothingResolvesLeavesTheModelToBeTyped() throws Exception {
        LlmConfig openai = LlmConfig.builder()
                .name("strict")
                .provider(StandardLlmModelProvider.LM_STUDIO)
                .model("${STRICT_MODEL}")
                .baseUrl("http://localhost:1234")
                .build();
        configs.save(openai);

        assertThat(fieldValue(json(controller.newPrice(openai.id().value()).getBody()), "model")).isNull();
    }

    @Test
    void anyModelMayBeTypedAndThePeriodsAreGroupedByModel() throws Exception {
        controller.create(claude.id().value(), form("claude-sonnet-5", "2026-01-01", "", "USD", "3", "15", ""));
        controller.create(claude.id().value(), form(" claude-opus-5 ", "2026-01-01", "", "USD", "15", "75", ""));
        controller.create(claude.id().value(), form("claude-sonnet-5", "2025-01-01", "2026-01-01", "USD", "4", "20", ""));

        assertThat(prices.findByConfigName("claude")).extracting(LlmPrice::model)
                .containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-sonnet-5");
        String section = json(controller.section(claude.id().value()).getBody());
        assertThat(section).contains("\"model\"").contains("Model")
                .contains("A price applies only to calls this config served with that model")
                .contains("it serves claude-sonnet-5 now");
        // opus first, then sonnet's two periods, oldest first
        int opus = section.indexOf("\"claude-opus-5\"");
        int sonnetOld = section.indexOf("\"2025-01-01\"");
        int sonnetNew = section.lastIndexOf("\"claude-sonnet-5\"");
        assertThat(opus).isPositive().isLessThan(sonnetOld);
        assertThat(sonnetOld).isLessThan(sonnetNew);
    }

    @Test
    void aSecondModelMayShareThePeriodButTheSameModelMayNot() throws Exception {
        controller.create(claude.id().value(), form("claude-sonnet-5", "2026-01-01", "", "USD", "3", "15", ""));

        controller.create(claude.id().value(), form("claude-opus-5", "2026-01-01", "", "USD", "15", "75", ""));
        String refused = json(controller.create(claude.id().value(),
                form("CLAUDE-SONNET-5", "2026-06-01", "", "USD", "2", "10", "")).getBody());

        assertThat(refused).contains("must not overlap");
        assertThat(prices.findAll()).hasSize(2);
    }

    @Test
    void aMissingModelKeepsTheDialogOpen() throws Exception {
        String refused = json(controller.create(claude.id().value(), form("", "2026-01-01", "", "USD", "3", "15", ""))
                .getBody());

        assertThat(refused).contains(LlmPricingComponent.DIALOG_ID).contains("needs the model");
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void editingAPriceStoredWithoutAModelOffersTheCurrentOne() throws Exception {
        LlmPrice legacy = new LlmPrice(ai.mindconnect.llm.management.domain.LlmPriceId.random(), "claude", null,
                LocalDate.parse("2026-01-01"), null, "USD", java.math.BigDecimal.ONE, java.math.BigDecimal.TEN, null);
        prices.save(legacy);

        assertThat(json(controller.section(claude.id().value()).getBody())).contains("any model");
        String dialog = json(controller.edit(claude.id().value(), legacy.id().value()).getBody());
        assertThat(fieldValue(dialog, "model")).isEqualTo("claude-sonnet-5");
    }

    /** The value of the form field {@code id} in a rendered patch, or null when it has none. */
    private static String fieldValue(String json, String id) throws Exception {
        var found = new ObjectMapper().readTree(json).findParents("id").stream()
                .filter(n -> id.equals(n.path("id").asText()) && n.has("fieldType"))
                .findFirst().orElseThrow(() -> new AssertionError("no field " + id + " in " + json));
        var value = found.get("value");
        return value == null || value.isNull() ? null : value.asText();
    }

    private static Map<String, Object> form(String from, String to, String currency, String in, String out,
                                            String cached) {
        return form("claude-sonnet-5", from, to, currency, in, out, cached);
    }

    private static Map<String, Object> form(String model, String from, String to, String currency, String in,
                                            String out, String cached) {
        Map<String, Object> raw = new HashMap<>();
        raw.put("model", model);
        raw.put("validFrom", from);
        raw.put("validTo", to);
        raw.put("currency", currency);
        raw.put("inputPerMillion", in);
        raw.put("outputPerMillion", out);
        raw.put("cachedInputPerMillion", cached);
        return raw;
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}

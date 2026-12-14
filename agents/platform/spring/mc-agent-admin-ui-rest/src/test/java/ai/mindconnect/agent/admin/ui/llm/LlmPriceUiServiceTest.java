package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;

import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Pricing section of an LLM config: it shows under the config, saves a
 * period through its own form, says why a period is refused, and follows its
 * config through a rename and a delete.
 */
class LlmPriceUiServiceTest {

    private final InMemoryLlmConfigRepository configs = new InMemoryLlmConfigRepository(TenantScope.local());
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());
    private final LlmPriceService service = new ai.mindconnect.llm.management.service.DefaultLlmPriceService(prices, configs);
    private final ai.mindconnect.llm.management.port.in.LlmConfigService configService =
            new ai.mindconnect.llm.management.service.DefaultLlmConfigService(configs, prices);
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-24T10:00:00Z"), ZoneOffset.UTC);
    private final LlmPriceUiService controller = new LlmPriceUiService(configService, service, clock,
            EnvVarResolver.none());
    private final LlmConfigUiService configController = new LlmConfigUiService(configService, controller,
            new LmStudioModelCatalog(new OkHttpClient(), new ObjectMapper()),
            new ModelListingProbe(new ProviderModelCatalog(new OkHttpClient(), new ObjectMapper()),
                    new LlmConfigResolver(EnvVarResolver.none(), SecretCipher.noEncryption())),
            TestAccess.none(), RegistryRuntime.empty());

    private LlmConfig claude;
    private LlmConfig alias;

    @BeforeEach
    void setUp() {
        claude = LlmConfig.of("claude", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-5")
                .withApiKey("key");
        alias = LlmConfig.alias("default", "claude");
        configs.save(claude);
        configs.save(alias);
    }

    @Test
    void theDetailAndEditPagesShowThePricingSectionUnderTheConfig() throws Exception {
        String detail = json(configController.detail(claude.id().value()).orElseThrow());
        assertThat(detail).contains("llm-config-detail-" + claude.id().value())
                .contains(LlmPricingComponent.TABLE_ID).contains("Add price…")
                .contains("/admin/llm-configs/" + claude.id().value() + "/prices/new");
        assertThat(detail.indexOf("llm-config-detail-")).isLessThan(detail.indexOf(LlmPricingComponent.TABLE_ID));

        String edit = json(configController.editForm(claude.id().value()).orElseThrow());
        assertThat(edit).contains("Edit LLM Config: claude").contains(LlmPricingComponent.TABLE_ID);
    }

    @Test
    void anAliasSaysWhoPricesIt() throws Exception {
        String detail = json(configController.detail(alias.id().value()).orElseThrow());

        assertThat(detail).contains("Priced by claude").doesNotContain("Add price…");
    }

    @Test
    void addingAPeriodSavesItAndReplacesTheTable() throws Exception {
        String dialog = json(controller.newPrice(claude.id().value()));
        assertThat(dialog).contains(LlmPricingComponent.DIALOG_ID).contains("\"2026-09-24\"")
                .contains("inputPerMillion").contains("cachedInputPerMillion");

        String saved = json(controller.create(claude.id().value(), form("2026-01-01", "", "usd", "3", "15", "0,30"))
                );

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
                );

        assertThat(prices.findByConfigName("claude")).singleElement()
                .satisfies(p -> assertThat(p.cachedInputPerMillion()).isNull());
        assertThat(saved).contains("as input");
    }

    @Test
    void the_note_under_the_prices_says_where_costs_are_shown() throws Exception {
        String section = json(((UiResponse.Json) controller.section(claude.id().value())).value());

        assertThat(section).contains("Sessions tab").contains("Traces").doesNotContain("Usage reports");
    }

    @Test
    void anOverlapKeepsTheDialogOpenWithTheReasonAndWhatWasTyped() throws Exception {
        controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""));

        String refused = json(controller.create(claude.id().value(),
                form("2026-06-01", "2026-12-01", "USD", "2", "10", "")));

        assertThat(refused).contains(LlmPricingComponent.DIALOG_ID).contains("must not overlap")
                .contains("2026-06-01").contains("\"2\"");
        assertThat(prices.findAll()).hasSize(1);
    }

    @Test
    void aPriceForAnAliasIsRefused() throws Exception {
        String refused = json(controller.create(alias.id().value(), form("2026-01-01", "", "USD", "3", "15", ""))
                );

        assertThat(refused).contains("is an alias").contains("uses the prices of 'claude'");
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void aNumberThatIsNoneIsSaidSo() throws Exception {
        String refused = json(controller.create(claude.id().value(), form("2026-01-01", "", "USD", "three", "15", ""))
                );

        assertThat(refused).contains("Input price is not a number");
    }

    @Test
    void editingAndRemovingAPeriod() throws Exception {
        controller.create(claude.id().value(), form("2026-01-01", "", "USD", "3", "15", ""));
        LlmPrice stored = prices.findAll().get(0);

        String dialog = json(controller.edit(claude.id().value(), stored.id().value()));
        assertThat(dialog).contains("Edit price: claude").contains("\"3\"");

        controller.update(claude.id().value(), stored.id().value(), form("2026-01-01", "2026-07-01", "USD", "2.5", "12", ""));
        assertThat(prices.findById(stored.id()).orElseThrow().validTo()).isEqualTo(LocalDate.parse("2026-07-01"));
        assertThat(prices.findById(stored.id()).orElseThrow().inputPerMillion()).isEqualByComparingTo("2.5");

        String removed = json(controller.remove(claude.id().value(), stored.id().value()));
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
        String dialog = json(controller.newPrice(claude.id().value()));

        assertThat(fieldValue(dialog, "model")).isEqualTo("claude-sonnet-5");
    }

    @Test
    void aPlaceholderModelIsPrefilledAsTheServerResolvesIt() throws Exception {
        LlmConfig openai = LlmConfig.of("openai-default", StandardLlmModelProvider.LM_STUDIO, "${OPENAI_MODEL:gpt-5.4-mini}")
                .withBaseUrl("http://localhost:1234");
        configs.save(openai);
        LlmPriceUiService withVariable = new LlmPriceUiService(configService, service, clock,
                EnvVarResolver.of(Map.of("OPENAI_MODEL", "bonsai-27b")));

        assertThat(fieldValue(json(withVariable.newPrice(openai.id().value())), "model"))
                .isEqualTo("bonsai-27b");
        assertThat(fieldValue(json(controller.newPrice(openai.id().value())), "model"))
                .isEqualTo("gpt-5.4-mini");
        assertThat(json(((UiResponse.Json) withVariable.section(openai.id().value())).value())).contains("it serves bonsai-27b now");
    }

    @Test
    void aPlaceholderNothingResolvesLeavesTheModelToBeTyped() throws Exception {
        LlmConfig openai = LlmConfig.of("strict", StandardLlmModelProvider.LM_STUDIO, "${STRICT_MODEL}")
                .withBaseUrl("http://localhost:1234");
        configs.save(openai);

        assertThat(fieldValue(json(controller.newPrice(openai.id().value())), "model")).isNull();
    }

    @Test
    void anyModelMayBeTypedAndThePeriodsAreGroupedByModel() throws Exception {
        controller.create(claude.id().value(), form("claude-sonnet-5", "2026-01-01", "", "USD", "3", "15", ""));
        controller.create(claude.id().value(), form(" claude-opus-5 ", "2026-01-01", "", "USD", "15", "75", ""));
        controller.create(claude.id().value(), form("claude-sonnet-5", "2025-01-01", "2026-01-01", "USD", "4", "20", ""));

        assertThat(prices.findByConfigName("claude")).extracting(LlmPrice::model)
                .containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-sonnet-5");
        String section = json(((UiResponse.Json) controller.section(claude.id().value())).value());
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
                form("CLAUDE-SONNET-5", "2026-06-01", "", "USD", "2", "10", "")));

        assertThat(refused).contains("must not overlap");
        assertThat(prices.findAll()).hasSize(2);
    }

    @Test
    void aMissingModelKeepsTheDialogOpen() throws Exception {
        String refused = json(controller.create(claude.id().value(), form("", "2026-01-01", "", "USD", "3", "15", ""))
                );

        assertThat(refused).contains(LlmPricingComponent.DIALOG_ID).contains("needs the model");
        assertThat(prices.findAll()).isEmpty();
    }

    @Test
    void editingAPriceStoredWithoutAModelOffersTheCurrentOne() throws Exception {
        LlmPrice legacy = new LlmPrice(ai.mindconnect.llm.management.domain.LlmPriceId.random(), "claude", null,
                LocalDate.parse("2026-01-01"), null, "USD", java.math.BigDecimal.ONE, java.math.BigDecimal.TEN, null);
        prices.save(legacy);

        assertThat(json(((UiResponse.Json) controller.section(claude.id().value())).value())).contains("any model");
        String dialog = json(controller.edit(claude.id().value(), legacy.id().value()));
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

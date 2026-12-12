package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.agent.admin.ui.route.LlmPriceRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;

import ai.mindconnect.agent.admin.ui.llm.LlmPricingComponent.Draft;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.domain.LlmPriceId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * LLM config screens: the endpoints of a config's Pricing section that add, edit and remove its
 * price periods.
 */
@UiEndpoint(name = "LlmPrice", value = LlmConfigUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class LlmPriceUiService {

    private final LlmConfigService llmConfigService;
    private final LlmPriceService llmPriceService;
    private final Clock clock;
    private final EnvVarResolver environment;

    public LlmPriceUiService(LlmConfigService llmConfigService, LlmPriceService llmPriceService, Clock clock,
                         EnvVarResolver environment) {
        this.llmConfigService = Objects.requireNonNull(llmConfigService, "llmConfigService");
        this.llmPriceService = Objects.requireNonNull(llmPriceService, "llmPriceService");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    static String currentModel(LlmConfig config, EnvVarResolver environment) {
        if (config.isAlias() || config.model() == null) return null;
        try {
            String model = LlmConfigResolver.resolvedModel(config, environment);
            return model == null || model.isBlank() ? null : model.strip();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String currentModel(LlmConfig config) {
        return currentModel(config, environment);
    }

    @UiGet("/{id}/prices")
    public UiResponse section(String id) {
        return UiResponse.json(pricing(config(id)));
    }

    public UiNode pricing(LlmConfig config) {
        return LlmPricingComponent.render(config, llmPriceService.getPrices(config.name()), today(),
                currentModel(config));
    }

    @UiGet("/{id}/prices/new")
    public UiPatch newPrice(String id) {
        LlmConfig c = config(id);
        return DialogPatch.open(LlmPricingComponent.DIALOG_ID, "Add price: " + c.name(), LlmPricingComponent.form(c,
                Draft.empty(today(), currentModel(c)),
                LlmPriceRoutes.create(LlmPricingComponent.FORM_ID, id), true, null));
    }

    @UiPost("/{id}/prices")
    public UiPatch create(String id, Map<String, Object> raw) {
        return save(config(id), LlmPriceId.random(), raw, true);
    }

    @UiGet("/{id}/prices/{priceId}/edit")
    public UiPatch edit(String id, String priceId) {
        LlmConfig c = config(id);
        return ownPrice(c, priceId)
                .map(p -> DialogPatch.open(LlmPricingComponent.DIALOG_ID, "Edit price: " + c.name(), LlmPricingComponent.form(c,
                Draft.of(p, currentModel(c)),
                        LlmPriceRoutes.update(LlmPricingComponent.FORM_ID, id, p.id().value()), false, null)))
                .orElseGet(() -> refreshed(c).toast(gone()));
    }

    @UiPost("/{id}/prices/{priceId}")
    public UiPatch update(String id, String priceId, Map<String, Object> raw) {
        LlmConfig c = config(id);
        Optional<LlmPrice> stored = ownPrice(c, priceId);
        if (stored.isEmpty()) return refreshed(c).toast(gone());
        return save(c, stored.get().id(), raw, false);
    }

    @UiDelete("/{id}/prices/{priceId}")
    public UiPatch remove(String id, String priceId) {
        LlmConfig c = config(id);
        Optional<LlmPrice> stored = ownPrice(c, priceId);
        if (stored.isEmpty()) return refreshed(c).toast(gone());
        llmPriceService.delete(stored.get().id());
        return refreshed(c).toast(UiToast.success("The period "
                + stored.get().period() + " is gone.").title("Price removed"));
    }

    private UiPatch save(LlmConfig config, LlmPriceId id, Map<String, Object> raw, boolean isNew) {
        FormBody body = new FormBody(raw);
        Draft draft = new Draft(body.str("model"), body.str("validFrom"), body.str("validTo"), body.str("currency"),
                body.str("inputPerMillion"), body.str("outputPerMillion"), body.str("cachedInputPerMillion"));
        UiTrigger target = isNew ? LlmPriceRoutes.create(LlmPricingComponent.FORM_ID, config.id().value())
                : LlmPriceRoutes.update(LlmPricingComponent.FORM_ID, config.id().value(), id.value());
        String title = (isNew ? "Add price: " : "Edit price: ") + config.name();
        try {
            LlmPrice price = new LlmPrice(id, config.name(), LlmPrice.requireModel(draft.model()),
                    date(draft.validFrom(), "Valid from"), date(draft.validTo(), "Valid to"),
                    draft.currency(),
                    rate(draft.input(), "Input"), rate(draft.output(), "Output"),
                    rate(draft.cachedInput(), "Cached input"));
            llmPriceService.save(price);
            return refreshed(config).toast(UiToast.success("The period "
                    + price.period() + " of " + price.model() + " is saved.")
                    .title(isNew ? "Price added" : "Price saved"));
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(LlmPricingComponent.DIALOG_ID, title, LlmPricingComponent.form(config, draft, target, isNew,
                    e.getMessage()));
        }
    }

    private LlmConfig config(String configId) {
        return llmConfigService.findConfig(LlmConfigId.of(configId))
                .orElseThrow(() -> DomainException.notFound("LLM config", configId));
    }

    private Optional<LlmPrice> ownPrice(LlmConfig config, String priceId) {
        return llmPriceService.findPrice(LlmPriceId.of(priceId)).filter(p -> p.configName().equals(config.name()));
    }

    private UiPatch refreshed(LlmConfig config) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(LlmPricingComponent.DIALOG_ID))
                .patch(UiPatch.Operation.replace(LlmPricingComponent.TABLE_ID,
                        LlmPricingComponent.table(config, llmPriceService.getPrices(config.name()), today())));
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    static LocalDate date(String value, String label) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        try {
            return LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(label + " is not a date: '" + v + "'");
        }
    }

    static BigDecimal rate(String value, String label) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip().replace(" ", "");
        if (v.indexOf(',') >= 0 && v.indexOf('.') < 0) v = v.replace(',', '.');
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " price is not a number: '" + value.strip() + "'");
        }
    }

    private static UiToast gone() {
        return UiToast.info("That price period is not there any more.").title("Nothing to change");
    }
}

package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.common.VersionedForm;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The LLM config screens. A config the application's configuration states (a
 * {@link ReadOnlyLlmConfigRepository} of the runtime's registry) is listed and
 * shown like the others, marked as such and without Edit and Delete: it is changed
 * where it is written. Who may pick a config as a model is the form's "Access"
 * field, and for a config of the configuration its detail's Access button. The
 * form's fields that redraw themselves are {@link LlmConfigFormUiService}'s.
 */
@UiEndpoint(name = "LlmConfig", value = LlmConfigUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class LlmConfigUiService {

    public static final String API = "/admin/api/llm-configs";

    private final LlmConfigService llmConfigService;
    private final LlmPriceUiService pricing;
    private final LmStudioModelCatalog lmStudioCatalog;
    private final ModelListingProbe providerListing;
    private final DefinitionAccess access;
    private final Supplier<Optional<ReadOnlyLlmConfigRepository>> configured;

    public LlmConfigUiService(LlmConfigService llmConfigService, LlmPriceUiService pricing,
                              LmStudioModelCatalog lmStudioCatalog, ModelListingProbe providerListing,
                              DefinitionAccess access, Supplier<Optional<ReadOnlyLlmConfigRepository>> configured) {
        this.llmConfigService = llmConfigService;
        this.pricing = pricing;
        this.lmStudioCatalog = lmStudioCatalog;
        this.providerListing = providerListing;
        this.access = access;
        this.configured = configured;
    }

    @UiGet
    public UiPage list() {
        return new LlmConfigListPage(llmConfigService.getConfigs(), fromConfiguration()).render();
    }

    @UiGet("/new")
    public UiPage newForm() {
        return withAccess(new LlmConfigFormPage(null, llmConfigService.getConfigs(), LlmConfigFormComponent.ModelChoice.none()).render(), null);
    }

    @UiGet("/{id}")
    public Optional<UiPage> detail(String id) {
        return llmConfigService.findConfig(LlmConfigId.of(id)).map(this::detailPage);
    }

    @UiGet("/byName/{name}")
    public Optional<UiPage> detailByName(String name) {
        return llmConfigService.findConfig(name).map(this::detailPage);
    }

    @UiGet("/{id}/edit")
    public Optional<UiPage> editForm(String id) {
        LlmConfigId configId = LlmConfigId.of(id);
        if (fromConfiguration().contains(configId)) {
            return detail(id);
        }
        return llmConfigService.findConfig(configId)
                .map(c -> withAccess(new LlmConfigFormPage(c, llmConfigService.getConfigs(),
                        modelChoiceFor(c)).pricing(pricing.pricing(c)).render(), c));
    }

    private LlmConfigFormComponent.ModelChoice modelChoiceFor(LlmConfig config) {
        if (config.isAlias()) return LlmConfigFormComponent.ModelChoice.none();
        if (config.provider() == StandardLlmModelProvider.LM_STUDIO) {
            return LlmConfigFormComponent.ModelChoice.ofLmStudio(lmStudioCatalog.fetch(config.baseUrl()));
        }
        if (!ProviderModelCatalog.supports(config.provider())) return LlmConfigFormComponent.ModelChoice.none();
        return LlmConfigFormComponent.ModelChoice.ofRemote(providerListing.stored(config));
    }

    @UiPost
    public UiPage create(Map<String, Object> raw) {
        LlmConfig saved = llmConfigService.save(LlmConfigForm.toConfig(null, raw));
        saveAccess(saved, raw);
        return list();
    }

    @UiPut("/{id}")
    public UiResponse update(String id, Map<String, Object> raw) {
        LlmConfig existing = llmConfigService.findConfig(LlmConfigId.of(id))
                .orElseThrow(() -> DomainException.notFound("LLM config", id));
        LlmConfig changed;
        try {
            changed = LlmConfigForm.toConfig(existing, raw);
        } catch (IllegalArgumentException e) {
            return UiResponse.patch(notSaved(e.getMessage()));
        }
        LlmConfig saved;
        try {
            saved = llmConfigService.save(changed.withVersion(VersionedForm.version(new FormBody(raw))));
        } catch (StaleVersionException e) {
            return UiResponse.patch(VersionedForm.changedMeanwhile("LLM config '" + existing.name() + "'"));
        }
        saveAccess(saved, raw);
        return UiResponse.page(list());
    }

    @UiDelete("/{id}")
    public UiPage delete(String id) {
        if (!llmConfigService.delete(LlmConfigId.of(id))) throw DomainException.notFound("LLM config", id);
        return list();
    }

    private static UiPatch notSaved(String reason) {
        return UiPatch.of().toast(UiToast.error(reason).title("LLM config not saved"));
    }

    private UiPage withAccess(UiPage page, LlmConfig config) {
        access.addTo(page, config == null ? null : AccessResource.LlmConfig.of(config.name()));
        return page;
    }

    private void saveAccess(LlmConfig config, Map<String, Object> raw) {
        access.save(AccessResource.LlmConfig.of(config.name()), new FormBody(raw));
    }

    private Set<LlmConfigId> fromConfiguration() {
        return configured.get()
                .map(given -> given.findAll().stream().map(LlmConfig::id).collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    private UiPage detailPage(LlmConfig config) {
        return new LlmConfigDetailPage(config, pricing.pricing(config), fromConfiguration().contains(config.id()))
                .render();
    }
}

package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.admin.ui.page.LlmConfigDetailPage;
import ai.mindconnect.agent.admin.ui.page.LlmConfigFormPage;
import ai.mindconnect.agent.admin.ui.page.LlmConfigListPage;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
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
    /** The Pricing section under a config. */
    private final LlmPriceUiService pricing;
    private final LlmModelCatalog llmModelCatalog;
    /** The form's "Access" field. */
    private final DefinitionAccess access;
    private final Supplier<Optional<ReadOnlyLlmConfigRepository>> configured;

    /** @param configured the configs the application's configuration states, if the runtime has any */
    public LlmConfigUiService(LlmConfigService llmConfigService, LlmPriceUiService pricing, LlmModelCatalog llmModelCatalog,
                              DefinitionAccess access, Supplier<Optional<ReadOnlyLlmConfigRepository>> configured) {
        this.llmConfigService = llmConfigService;
        this.pricing = pricing;
        this.llmModelCatalog = llmModelCatalog;
        this.access = access;
        this.configured = configured;
    }

    @UiGet
    public UiPage list() {
        return new LlmConfigListPage(llmConfigService.getConfigs(), fromConfiguration()).render();
    }

    @UiGet("/new")
    public UiPage newForm() {
        return withAccess(new LlmConfigFormPage(null, llmConfigService.getConfigs()).render(), null);
    }

    @UiGet("/{id}")
    public Optional<UiPage> detail(String id) {
        return llmConfigService.findConfig(LlmConfigId.of(id)).map(this::detailPage);
    }

    @UiGet("/byName/{name}")
    public Optional<UiPage> detailByName(String name) {
        return llmConfigService.findConfig(name).map(this::detailPage);
    }

    /**
     * The edit form; for an LM Studio config with its server's model list. A config of the
     * application's configuration has none: its read-only detail stands in for it.
     */
    @UiGet("/{id}/edit")
    public Optional<UiPage> editForm(String id) {
        LlmConfigId configId = LlmConfigId.of(id);
        if (fromConfiguration().contains(configId)) {
            return detail(id);
        }
        return llmConfigService.findConfig(configId)
                .map(c -> withAccess(new LlmConfigFormPage(c, llmConfigService.getConfigs(),
                        llmModelCatalog.choicesFor(c)).pricing(pricing.pricing(c)).render(), c));
    }

    @UiPost
    public UiPage create(Map<String, Object> raw) {
        LlmConfig saved = llmConfigService.save(LlmConfigForm.toConfig(null, raw));
        saveAccess(saved, raw);
        return list();
    }

    /**
     * The list, a {@link UiPage}; when the config was saved since the form was opened, or the form says
     * something the config cannot be, a {@link UiPatch} toast that keeps the form.
     *
     * @throws DomainException NOT_FOUND for no such config
     */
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

    /** @throws DomainException NOT_FOUND for no such config */
    @UiDelete("/{id}")
    public UiPage delete(String id) {
        if (!llmConfigService.delete(LlmConfigId.of(id))) throw DomainException.notFound("LLM config", id);
        return list();
    }

    /** The form stays open; the toast says why nothing was saved. */
    private static UiPatch notSaved(String reason) {
        return UiPatch.of().toast(UiToast.error(reason).title("LLM config not saved"));
    }

    /** The page with the form's "Access" field for those who may manage the namespace. */
    private UiPage withAccess(UiPage page, LlmConfig config) {
        access.addTo(page, config == null ? null : AccessResource.LlmConfig.of(config.name()));
        return page;
    }

    /** Saves what the form says about who may pick {@code config}; a rename took its grants along already. */
    private void saveAccess(LlmConfig config, Map<String, Object> raw) {
        access.save(AccessResource.LlmConfig.of(config.name()), new FormBody(raw));
    }

    /** The ids of the configs the application's configuration states; none where it states none. */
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

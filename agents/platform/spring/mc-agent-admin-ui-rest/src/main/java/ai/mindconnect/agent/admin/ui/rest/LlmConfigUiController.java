package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.service.VersionedForms;
import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import org.springframework.beans.factory.ObjectProvider;
import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent.ModelChoices;
import ai.mindconnect.agent.admin.ui.component.LlmPricingComponent;
import ai.mindconnect.agent.admin.ui.page.LlmConfigDetailPage;
import ai.mindconnect.agent.admin.ui.page.LlmConfigFormPage;
import ai.mindconnect.agent.admin.ui.page.LlmConfigListPage;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModel;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The LLM config screens. A config the application's configuration states (a
 * {@link ReadOnlyLlmConfigRepository} of the runtime's registry) is listed and
 * shown like the others, marked as such and without Edit and Delete: it is changed
 * where it is written. Who may pick a config as a model is the form's "Access"
 * field, and for a config of the configuration its detail's Access button.
 */
@RestController
@RequestMapping("/admin/api/llm-configs")
public class LlmConfigUiController {

    private final LlmConfigService llmConfigService;
    private final LlmPriceService llmPriceService;
    private final SecretCipher encryption;
    private final EnvVarResolver environment;
    private final LmStudioModelCatalog lmStudio;
    private final ModelListingProbe modelListing;
    private final ObjectProvider<PluginRegistry> registry;
    /** The form's "Access" field. */
    private DefinitionAccess access;

    public LlmConfigUiController(LlmConfigService llmConfigService,
                                 LlmPriceService llmPriceService,
                                 SecretCipher encryption,
                                 ObjectProvider<EnvVarResolver> environment,
                                 OkHttpClient httpClient,
                                 ObjectMapper objectMapper,
                                 ObjectProvider<PluginRegistry> registry) {
        this.llmPriceService = llmPriceService;
        this.registry = registry;
        this.llmConfigService = llmConfigService;
        this.encryption = encryption;
        this.environment = environment.getIfAvailable(EnvVarResolver::system);
        this.lmStudio = new LmStudioModelCatalog(httpClient, objectMapper);
        this.modelListing = new ModelListingProbe(new ProviderModelCatalog(httpClient, objectMapper),
                this.environment, encryption);
    }

    /**
     * The "Access" field of the form. Set by method, not by constructor: the constructor's parameter list is
     * at the architecture rules' limit.
     */
    @org.springframework.beans.factory.annotation.Autowired
    void access(DefinitionAccess access) {
        this.access = access;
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

    /** The Pricing section under a config. */
    private UiNode pricing(LlmConfig config) {
        return LlmPricingComponent.render(config, llmPriceService.getPrices(config.name()),
                java.time.LocalDate.now(java.time.ZoneOffset.UTC),
                LlmPriceUiController.currentModel(config, environment));
    }

    /**
     * Backs the form's "Encrypt" helper. Already-tagged values ({@code enc:} /
     * {@code plain:}) and {@code ${VAR}} placeholders pass through unchanged.
     */
    @PostMapping("/encrypt-key")
    public UiPatch encryptKey(@RequestParam("form") String formId,
                              @RequestParam(value = "id", required = false) String idValue,
                              @RequestBody Map<String, Object> raw) {
        String key = new FormBody(raw).str("apiKey");
        String shown = key;
        if (key != null && !key.isBlank()
                && !key.startsWith(SecretCipher.ENC)
                && !key.startsWith(SecretCipher.PLAIN)
                && !EnvVarResolver.containsPlaceholder(key)) {
            try {
                shown = SecretCipher.ENC + encryption.encrypt(key);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to encrypt API key", e);
            }
        }
        LlmConfigId id = idValue == null || idValue.isBlank() ? null : LlmConfigId.of(idValue);
        LlmModelProvider provider = LlmConfigForm.providerFrom(new FormBody(raw));
        // The rebuilt field keeps the trigger that reloads the model list, which
        // then says that an encrypted key is only listed once the config is saved.
        String swapUrl = ProviderModelCatalog.supports(provider)
                ? LlmConfigFormComponent.swapUrl(formId, id) : null;
        return UiPatch.of().patch(UiPatch.Operation.replace("apiKey",
                LlmConfigFormComponent.apiKeyField(shown, formId, id, swapUrl)));
    }

    /**
     * Re-renders every dependent group when a field the form hangs on switched.
     * Values the admin already typed win over the stored config, so toggling
     * never loses input; a base URL someone typed themselves is never overwritten.
     */
    @PostMapping("/field-groups")
    public UiPatch fieldGroups(@RequestParam("form") String formId,
                               @RequestParam(value = "id", required = false) String idValue,
                               @RequestParam(value = "reason", required = false) String reason,
                               @RequestBody Map<String, Object> raw) {
        var body = new FormBody(raw);
        LlmConfigId id = idValue == null || idValue.isBlank()
                ? null : LlmConfigId.of(idValue);
        LlmConfig config = id == null ? null : llmConfigService.findConfig(id).orElse(null);
        boolean isAlias = body.bool("isAlias",
                config != null && config.isAlias());
        LlmConfigType type = LlmConfigForm.typeFrom(body, config != null ? config.type() : LlmConfigType.CHAT);
        LlmModelProvider provider = LlmConfigForm.providerFrom(body);
        if (provider == null && config != null) provider = config.provider();
        String model = or(body.str("model"), config == null ? null : config.model());
        String apiKey = or(body.str("apiKey"), config == null ? null : config.apiKey());
        String baseUrl = baseUrlFor(provider,
                or(body.str("baseUrl"), config == null ? null : config.baseUrl()),
                "provider".equals(reason));

        ModelChoices choices = ModelChoices.none();
        LlmConfigFormComponent.ModelPrefill prefill = null;
        boolean modelPicked = "model".equals(reason);
        boolean contextEmpty = body.numOrNull("contextWindowTokens") == null;
        String pickedId = null;
        if (!isAlias && provider == StandardLlmModelProvider.LM_STUDIO) {
            ModelListing<LmStudioModel> catalog = lmStudio.fetch(baseUrl);
            choices = ModelChoices.ofLmStudio(catalog);
            LmStudioModel picked = catalog.find(m -> m.id().equals(model));
            if (picked != null) {
                pickedId = picked.id();
                if (modelPicked || contextEmpty) {
                    prefill = LlmConfigFormComponent.ModelPrefill.of(picked);
                }
            }
        } else if (!isAlias && ProviderModelCatalog.supports(provider)) {
            ModelListing<ProviderModelCatalog.Model> catalog = modelListing.submitted(provider, baseUrl, apiKey, config);
            choices = ModelChoices.ofRemote(catalog);
            ProviderModelCatalog.Model picked = catalog.find(m -> m.id().equals(model));
            if (picked != null) {
                pickedId = picked.id();
                if (modelPicked || contextEmpty) {
                    prefill = LlmConfigFormComponent.ModelPrefill.of(picked);
                }
            }
        }
        String suggestedName = null;
        String name = body.str("name");
        if (modelPicked && pickedId != null && (name == null || name.isBlank())) {
            suggestedName = LlmConfigFormComponent.suggestedName(pickedId);
        }
        UiPatch patch = UiPatch.of();
        if (suggestedName != null) {
            patch.patch(UiPatch.Operation.replace("name", LlmConfigFormComponent.nameField(suggestedName)));
        }
        return patch
                .patch(UiPatch.Operation.replace("llm-alias-cfg",
                        LlmConfigFormComponent.aliasGroup(isAlias,
                                or(body.str("delegatesTo"), config == null ? null : config.delegatesTo()),
                                config == null ? null : config.id(), llmConfigService.getConfigs())))
                .patch(UiPatch.Operation.replace("llm-base-cfg",
                        LlmConfigFormComponent.withHiddenIf(isAlias,
                                LlmConfigFormComponent.baseGroup(new LlmConfigFormComponent.BaseValues(
                                        type.name(),
                                        provider == null ? null : provider.id(),
                                        model,
                                        baseUrl,
                                        apiKey),
                                        formId, id, choices))))
                .patch(UiPatch.Operation.replace("llm-type-cfg",
                        LlmConfigFormComponent.withHiddenIf(isAlias,
                                LlmConfigFormComponent.typeGroup(type, config, prefill,
                                        llmConfigService.getConfigs()))))
                .patch(UiPatch.Operation.replace("llm-provider-params",
                        LlmConfigFormComponent.withHiddenIf(isAlias,
                                LlmConfigFormComponent.providerParamsGroup(provider, type, config))));
    }

    private static String or(String formValue, String stored) {
        return formValue != null ? formValue : stored;
    }

    /**
     * Right after the provider select changed, another provider's default in the
     * field is replaced — leaving it would point Mistral at OpenAI. Any other
     * re-render keeps a non-empty URL, even one that equals a provider's default.
     */
    static String baseUrlFor(LlmModelProvider provider, String baseUrl, boolean providerSwitched) {
        if (provider == null) return baseUrl;
        boolean empty = baseUrl == null || baseUrl.isBlank();
        if (empty || (providerSwitched && StandardLlmModelProvider.isADefaultBaseUrl(baseUrl))) {
            return provider.defaultBaseUrl();
        }
        return baseUrl;
    }

    /** The ids of the configs the application's configuration states; none where it states none. */
    private Set<LlmConfigId> fromConfiguration() {
        return registry.stream().findFirst()
                .flatMap(found -> found.find(ReadOnlyLlmConfigRepository.class))
                .map(given -> given.findAll().stream().map(LlmConfig::id).collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    private UiPage detailPage(LlmConfig config) {
        return new LlmConfigDetailPage(config, pricing(config), fromConfiguration().contains(config.id())).render();
    }

    @GetMapping
    public UiPage list() {
        return new LlmConfigListPage(llmConfigService.getConfigs(), fromConfiguration()).render();
    }

    @GetMapping("/new")
    public UiPage newForm() {
        return withAccess(new LlmConfigFormPage(null, llmConfigService.getConfigs()).render(), null);
    }

    @GetMapping("/{id}")
    public ResponseEntity<UiPage> detail(@PathVariable("id") String idValue) {
        LlmConfigId id = LlmConfigId.of(idValue);
        return llmConfigService.findConfig(id)
                .map(c -> ResponseEntity.ok(detailPage(c)))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/byName/{name}")
    public ResponseEntity<UiPage> detailByName(@PathVariable String name) {
        return llmConfigService.findConfig(name)
                .map(c -> ResponseEntity.ok(detailPage(c)))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * The edit form; for an LM Studio config with its server's model list. A config of the
     * application's configuration has none: its read-only detail stands in for it.
     */
    @GetMapping("/{id}/edit")
    public ResponseEntity<UiPage> editForm(@PathVariable("id") String idValue) {
        LlmConfigId id = LlmConfigId.of(idValue);
        if (fromConfiguration().contains(id)) {
            return detail(idValue);
        }
        return llmConfigService.findConfig(id)
                .map(c -> ResponseEntity.ok(withAccess(new LlmConfigFormPage(c, llmConfigService.getConfigs(),
                        modelChoicesFor(c)).pricing(pricing(c)).render(), c)))
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * The model list to open the edit form with: LM Studio's catalog for an LM
     * Studio config, the provider's own listing for anything that publishes
     * one, nothing for an alias or Azure OpenAI.
     */
    private ModelChoices modelChoicesFor(LlmConfig config) {
        if (config.isAlias()) return ModelChoices.none();
        if (config.provider() == StandardLlmModelProvider.LM_STUDIO) {
            return ModelChoices.ofLmStudio(lmStudio.fetch(config.baseUrl()));
        }
        if (!ProviderModelCatalog.supports(config.provider())) return ModelChoices.none();
        return ModelChoices.ofRemote(modelListing.stored(config));
    }

    @PostMapping
    public UiPage create(@RequestBody Map<String, Object> raw) {
        LlmConfig saved = llmConfigService.save(LlmConfigForm.toConfig(null, raw));
        saveAccess(saved, raw);
        return list();
    }

    /** The form stays open; the toast says why nothing was saved. */
    private static UiPatch notSaved(String reason) {
        return UiPatch.of().toast(UiToast.error(reason).title("LLM config not saved"));
    }

    /** When the config was saved since the form was opened, the form stays with a toast. */
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable("id") String idValue,
                                    @RequestBody Map<String, Object> raw) {
        LlmConfig existing = llmConfigService.findConfig(LlmConfigId.of(idValue)).orElse(null);
        if (existing == null) {
            return ResponseEntity.notFound().build();
        }
        LlmConfig changed;
        try {
            changed = LlmConfigForm.toConfig(existing, raw);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.ok(notSaved(e.getMessage()));
        }
        LlmConfig saved;
        try {
            saved = llmConfigService.save(changed.withVersion(VersionedForms.version(new FormBody(raw))));
        } catch (StaleVersionException e) {
            return ResponseEntity.ok(VersionedForms.changedMeanwhile("LLM config '" + existing.name() + "'"));
        }
        saveAccess(saved, raw);
        return ResponseEntity.ok(list());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<UiPage> delete(@PathVariable("id") String idValue) {
        return llmConfigService.delete(LlmConfigId.of(idValue))
                ? ResponseEntity.ok(list()) : ResponseEntity.notFound().build();
    }

}

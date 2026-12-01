package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.LlmConfigFormComponent;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import org.springframework.beans.factory.ObjectProvider;
import ai.mindconnect.adminui.ui.page.LlmConfigDetailPage;
import ai.mindconnect.adminui.ui.page.LlmConfigFormPage;
import ai.mindconnect.adminui.ui.page.LlmConfigListPage;
import ai.mindconnect.adminui.ui.component.LlmConfigFormComponent.ModelChoices;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModel;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.adminui.ui.component.LlmPricingComponent;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The LLM config screens. A config the application's configuration states (a
 * {@link ReadOnlyLlmConfigRepository} of the runtime's registry) is listed and
 * shown like the others, marked as such and without Edit and Delete: it is changed
 * where it is written.
 */
@RestController
@RequestMapping("/admin/api/llm-configs")
public class LlmConfigUiController {

    private final LlmConfigRepository repository;
    private final LlmConfigService llmConfigService;
    private final EncryptionHelper encryption;
    private final EnvVarResolver environment;
    private final LmStudioModelCatalog lmStudio;
    private final ProviderModelCatalog providerModelCatalog;
    private final ObjectProvider<PluginRegistry> registry;

    public LlmConfigUiController(LlmConfigRepository repository,
                                 LlmConfigService llmConfigService,
                                 EncryptionHelper encryption,
                                 ObjectProvider<EnvVarResolver> environment,
                                 OkHttpClient httpClient,
                                 ObjectMapper objectMapper,
                                 ObjectProvider<PluginRegistry> registry) {
        this.repository = repository;
        this.registry = registry;
        this.llmConfigService = llmConfigService;
        this.encryption = encryption;
        this.environment = environment.getIfAvailable(EnvVarResolver::system);
        this.lmStudio = new LmStudioModelCatalog(httpClient, objectMapper);
        this.providerModelCatalog = new ProviderModelCatalog(httpClient, objectMapper);
    }

    /** The Pricing section under a config, or null when this host keeps no prices. */
    private UiNode pricing(LlmConfig config) {
        return llmConfigService.prices().map(llmPriceService -> LlmPricingComponent.render(config, llmPriceService.pricesOf(config.name()),
                java.time.LocalDate.now(java.time.ZoneOffset.UTC),
                LlmPriceUiController.currentModel(config, environment))).orElse(null);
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
                && !key.startsWith(EncryptionHelper.ENC)
                && !key.startsWith(EncryptionHelper.PLAIN)
                && !EnvVarResolver.containsPlaceholder(key)) {
            try {
                shown = EncryptionHelper.ENC + encryption.encrypt(key);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to encrypt API key", e);
            }
        }
        LlmConfigId id = idValue == null || idValue.isBlank() ? null : LlmConfigId.of(idValue);
        LlmModelProvider provider = LlmConfigForm.providerFrom(new FormBody(raw));
        // The rebuilt field keeps the trigger that reloads the model list —
        // an encrypted key is exactly when the list becomes fetchable.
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
        LlmConfig config = id == null ? null : repository.findById(id).orElse(null);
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
            ModelListing<ProviderModelCatalog.Model> catalog =
                    remoteModels(provider, baseUrl,
                            // The form shows only the mask for a stored key: the listing is asked with the key itself.
                            LlmConfigForm.MASKED_KEY.equals(apiKey) && config != null ? config.apiKey() : apiKey);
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
                                config == null ? null : config.id(), repository.findAll())))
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
                                        repository.findAll()))))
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
        return new LlmConfigListPage(repository.findAll(), fromConfiguration()).render();
    }

    @GetMapping("/new")
    public UiPage newForm() {
        return new LlmConfigFormPage(null, repository.findAll()).render();
    }

    @GetMapping("/{id}")
    public ResponseEntity<UiPage> detail(@PathVariable("id") String idValue) {
        LlmConfigId id = LlmConfigId.of(idValue);
        return repository.findById(id)
                .map(c -> ResponseEntity.ok(detailPage(c)))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/byName/{name}")
    public ResponseEntity<UiPage> detailByName(@PathVariable String name) {
        return repository.findByName(name)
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
        return repository.findById(id)
                .map(c -> ResponseEntity.ok(new LlmConfigFormPage(c, repository.findAll(),
                        modelChoicesFor(c)).pricing(pricing(c)).render()))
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
        return ModelChoices.ofRemote(remoteModels(config.provider(), config.baseUrl(), config.apiKey()));
    }

    /** Asked with the key as it is stored: {@code ${VAR}} expanded and {@code enc:} decrypted, as before a call. */
    private ModelListing<ProviderModelCatalog.Model> remoteModels(LlmModelProvider provider, String baseUrl, String apiKey) {
        LlmConfig probe = new LlmConfig(LlmConfigId.random(), "probe", provider, null, baseUrl, apiKey,
                0, 0, Map.of(), null, false, null, null, null, LlmConfigType.CHAT, null, List.of(), null);
        LlmConfig asked = probe;
        try {
            asked = LlmConfigResolver.resolved(probe, environment, encryption);
        } catch (RuntimeException e) {
            // A key that cannot be decrypted (a rotated secret) must not take
            // down the form: the listing simply fails and says why.
        }
        return providerModelCatalog.fetch(asked);
    }

    @PostMapping
    public UiPage create(@RequestBody Map<String, Object> raw) {
        llmConfigService.save(LlmConfigForm.toConfig(null, raw));
        return list();
    }

    /** When the config was saved since the form was opened, the form stays with a toast. */
    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable("id") String idValue,
                                    @RequestBody Map<String, Object> raw) {
        LlmConfig existing = repository.findById(LlmConfigId.of(idValue)).orElse(null);
        if (existing == null) {
            return ResponseEntity.notFound().build();
        }
        try {
            llmConfigService.save(LlmConfigForm.toConfig(existing, raw).withVersion(VersionedForms.version(new FormBody(raw))));
        } catch (StaleVersionException e) {
            return ResponseEntity.ok(VersionedForms.changedMeanwhile("LLM config '" + existing.name() + "'"));
        }
        return ResponseEntity.ok(list());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<UiPage> delete(@PathVariable("id") String idValue) {
        return llmConfigService.delete(LlmConfigId.of(idValue))
                ? ResponseEntity.ok(list()) : ResponseEntity.notFound().build();
    }

}

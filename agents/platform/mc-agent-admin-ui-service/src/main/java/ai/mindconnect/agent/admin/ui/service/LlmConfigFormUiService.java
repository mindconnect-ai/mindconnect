package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent;
import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent.ModelChoice;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModel;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Map;

/**
 * The fields of the LLM config form that redraw themselves: the API key once encrypted, and the groups
 * that hang on the provider, the type, the alias switch and the picked model.
 */
@UiEndpoint(name = "LlmConfigForm", value = LlmConfigUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class LlmConfigFormUiService {

    private final LlmConfigService llmConfigService;
    private final SecretCipher encryption;
    private final LlmModelCatalog llmModelCatalog;

    public LlmConfigFormUiService(LlmConfigService llmConfigService, SecretCipher encryption,
                                  LlmModelCatalog llmModelCatalog) {
        this.llmConfigService = llmConfigService;
        this.encryption = encryption;
        this.llmModelCatalog = llmModelCatalog;
    }

    /**
     * Backs the form's "Encrypt" helper. Already-tagged values ({@code enc:} /
     * {@code plain:}) and {@code ${VAR}} placeholders pass through unchanged.
     */
    @UiPost("/encrypt-key")
    public UiPatch encryptKey(@UiQuery(value = "form", required = true) String formId,
                              @UiQuery("id") String idValue, Map<String, Object> raw) {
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
    @UiPost("/field-groups")
    public UiPatch fieldGroups(@UiQuery(value = "form", required = true) String formId,
                               @UiQuery("id") String idValue, @UiQuery("reason") String reason,
                               Map<String, Object> raw) {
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

        ModelChoice modelChoice = ModelChoice.none();
        LlmConfigFormComponent.ModelPrefill prefill = null;
        boolean modelPicked = "model".equals(reason);
        boolean contextEmpty = body.numOrNull("contextWindowTokens") == null;
        String pickedId = null;
        if (!isAlias && provider == StandardLlmModelProvider.LM_STUDIO) {
            ModelListing<LmStudioModel> catalog = llmModelCatalog.lmStudio().fetch(baseUrl);
            modelChoice = ModelChoice.ofLmStudio(catalog);
            LmStudioModel picked = catalog.find(m -> m.id().equals(model));
            if (picked != null) {
                pickedId = picked.id();
                if (modelPicked || contextEmpty) {
                    prefill = LlmConfigFormComponent.ModelPrefill.of(picked);
                }
            }
        } else if (!isAlias && ProviderModelCatalog.supports(provider)) {
            ModelListing<ProviderModelCatalog.Model> catalog = llmModelCatalog.listing().submitted(provider, baseUrl, apiKey,
                    config);
            modelChoice = ModelChoice.ofRemote(catalog);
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
                                LlmConfigFormComponent.baseGroup(new LlmConfigFormComponent.BaseSetting(
                                        type.name(),
                                        provider == null ? null : provider.id(),
                                        model,
                                        baseUrl,
                                        apiKey),
                                        formId, id, modelChoice))))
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
}

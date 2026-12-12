package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModel;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Create/edit form for an LLM configuration ({@code null} config for new).
 * Its groups are swapped in place when type, provider or model change, so
 * typed input survives.
 */
public final class LlmConfigFormComponent implements UiComponent {

    private final LlmConfig config;
    private final List<LlmConfig> allConfigs;
    private final ModelChoice modelChoice;

    /**
     * @param config     {@code null} for the "new config" form
     * @param allConfigs the choices for delegation and fallbacks
     * @param modelChoice     {@link ModelChoice#none()} when the Model field stays text
     */
    public LlmConfigFormComponent(LlmConfig config, List<LlmConfig> allConfigs, ModelChoice modelChoice) {
        this.config = config;
        this.allConfigs = allConfigs;
        this.modelChoice = modelChoice == null ? ModelChoice.none() : modelChoice;
    }

    /**
     * The model list behind the Model field: LM Studio's native catalog (which
     * also reports context lengths and capabilities) or the provider's
     * {@code /v1/models} listing, at most one. {@link #none()} for a provider
     * nobody can ask, for alias mode, and before a provider is picked.
     */
    public record ModelChoice(ModelListing<LmStudioModel> lmStudio,
                               ModelListing<ProviderModelCatalog.Model> remote) {

        public static ModelChoice none() {
            return new ModelChoice(null, null);
        }

        public static ModelChoice ofLmStudio(ModelListing<LmStudioModel> lmStudio) {
            return new ModelChoice(lmStudio, null);
        }

        public static ModelChoice ofRemote(ModelListing<ProviderModelCatalog.Model> remote) {
            return new ModelChoice(null, remote);
        }

        /** Is there a catalog at all — answering or not? A null one means "do not even try". */
        public boolean isEmpty() {
            return lmStudio == null && remote == null;
        }
    }

    /**
     * The values the base group shows: from the submitted form on a swap (so
     * typed input survives), from the stored config on first render. Each may be {@code null}.
     */
    public record BaseSetting(String type, String provider, String model, String baseUrl, String apiKey) {
    }

    /**
     * What the form fills in after a model was picked from a catalog, with a hint
     * saying where it came from. {@code null} means "show what the config has".
     */
    public record ModelPrefill(Integer contextWindowTokens, Set<LlmCapability> capabilities, String hint) {

        public static ModelPrefill of(LmStudioModel model) {
            Integer ctx = model.effectiveContextLength();
            String hint;
            if (ctx == null) {
                hint = null;
            } else if (model.loaded()) {
                hint = "From LM Studio: the model is loaded with " + ctx + " tokens";
                if (model.maxContextLength() != null && !model.maxContextLength().equals(ctx)) {
                    hint += " (it takes up to " + model.maxContextLength() + ")";
                }
                hint += ".";
            } else {
                hint = "From LM Studio: the model's maximum, " + ctx + " tokens. It is not loaded "
                        + "right now — LM Studio may load it with a smaller context; lower this if so.";
            }
            return new ModelPrefill(ctx, model.capabilities(), hint);
        }

        /**
         * Only some providers report a window; capabilities stay untouched,
         * because a {@code /v1/models} listing does not say what a model reads.
         */
        public static ModelPrefill of(ProviderModelCatalog.Model model) {
            if (model == null || model.contextWindowTokens() == null) return null;
            return new ModelPrefill(model.contextWindowTokens(), null,
                    "From the provider: " + model.contextWindowTokens() + " tokens for "
                            + model.id() + ".");
        }
    }

    @Override
    public String id() {
        return config == null ? "llm-config-new" : "llm-config-" + config.id().value();
    }

    /**
     * The API key as stored ({@code enc:…} stays encrypted), with an Encrypt
     * helper that turns a typed plain key into its {@code enc:} form. Static,
     * because the {@code /encrypt-key} patch rebuilds it.
     *
     * @param configId {@code null} on the "new config" form
     * @param swapUrl  entering a key reloads the model list, which needs the key;
     *                 {@code null} for a provider whose models cannot be listed
     */
    public static UiField apiKeyField(String value, String formId,
                                      ai.mindconnect.llm.management.domain.LlmConfigId configId, String swapUrl) {
        UiField field = UiField.password("apiKey", "API Key", value)
                .asEditable()
                .hint("Stored as enc:… — type a key and press Encrypt, or use a ${VAR} placeholder. "
                        + "Leave empty for keyless / local endpoints."
                        + (swapUrl == null ? "" : " Entering it loads the provider's model list."))
                .trailing(UiAction.secondary("encrypt-key", "Encrypt").icon("lock")
                        .onClick(UiTrigger.api("POST",
                                "/admin/api/llm-configs/encrypt-key?form=" + formId
                                        + (configId == null ? "" : "&id=" + configId.value()), formId)));
        // A key that just arrived is what turns the Model text field into a dropdown.
        return swapUrl == null ? field : field.onChange(UiTrigger.api("POST", swapUrl, formId));
    }

    /** Where every in-place swap of this form goes. */
    public static String swapUrl(String formId, ai.mindconnect.llm.management.domain.LlmConfigId configId) {
        return "/admin/api/llm-configs/field-groups?form=" + formId
                + (configId == null ? "" : "&id=" + configId.value());
    }

    /**
     * The type-specific settings, swapped in place when the type changes.
     *
     * @param prefill    {@code null} to show the config's own values
     * @param allConfigs the choices for the fallback models
     */
    public static ai.mindconnect.ui.model.UiFieldGroup typeGroup(LlmConfigType type, LlmConfig config,
                                                                 ModelPrefill prefill,
                                                                 List<LlmConfig> allConfigs) {
        var group = ai.mindconnect.ui.model.UiFieldGroup.of("llm-type-cfg", type.label() + " settings");
        Integer contextWindow = prefill != null && prefill.contextWindowTokens() != null
                ? prefill.contextWindowTokens()
                : config == null ? null : config.contextWindowTokens();
        String contextHint = prefill != null && prefill.hint() != null ? prefill.hint() : null;
        if (type == LlmConfigType.SPEECH_TO_TEXT) {
            return group.hint("A transcription call has no sampling settings. Language, prompt "
                    + "and response format are provider parameters, in the group below.");
        }
        if (type == LlmConfigType.TEXT_TO_SPEECH) {
            return group.hint("A speech call has no sampling settings. The voice (e.g. nova) and "
                    + "instructions for the speaking style are provider parameters, in the group below.");
        }
        if (type == LlmConfigType.EMBEDDING) {
            group.field(UiField.number("contextWindowTokens", "Max Input Tokens", contextWindow).asEditable()
                    .hint(contextHint != null ? contextHint
                            : "Optional — the embedding model's input window, used to size chunks"));
            return group;
        }
        group.field(capabilitiesField(config, prefill == null ? null : prefill.capabilities()))
                .field(UiField.number("defaultTemperature", "Temperature",
                        config == null ? 0.7 : config.defaultTemperature()).asEditable())
                .field(UiField.number("maxOutputTokens", "Max Output Tokens",
                        config == null ? 4096 : config.maxOutputTokens()).asEditable())
                .field(UiField.number("contextWindowTokens", "Context Window Tokens", contextWindow).asEditable()
                        .hint(contextHint != null ? contextHint : "Optional — used for token budget calculations"))
                .field(UiField.bool("retryEnabled", "Retry on rate limit (429/529)",
                        config != null && config.retry() != null && config.retry().enabled())
                        .asEditable()
                        .hint("If off, requests fail fast on a rate-limit / overload error. Turn on to retry with backoff."))
                .field(UiField.number("retryMaxAttempts", "Retry · Max Attempts",
                        retryInt(config, c -> c.retry().maxAttempts(), 4)).asEditable()
                        .hint("Total tries including the first (e.g. 4 = 1 try + 3 retries). Only used when retry is on."))
                .field(UiField.number("retryBaseBackoffMillis", "Retry · Base Backoff (ms)",
                        retryLong(config, c -> c.retry().baseBackoffMillis(), 2000)).asEditable()
                        .hint("Wait before the first retry; doubles each subsequent attempt."))
                .field(UiField.number("retryMaxBackoffMillis", "Retry · Max Backoff (ms)",
                        retryLong(config, c -> c.retry().maxBackoffMillis(), 30000)).asEditable()
                        .hint("Upper bound for a single backoff wait (a server Retry-After header still wins)."))
                .field(UiField.number("maxConcurrentRequests", "Max Concurrent Requests",
                        config != null && config.rateLimit() != null
                                ? config.rateLimit().maxConcurrentRequests() : null).asEditable()
                        .hint("Caps in-flight LLM requests for this config (across turns, sub-agents, tool loops). Leave empty for unlimited. Use it to stay under a provider's rate limit when run_agents fans out."))
                .field(fallbackModelsField(config, allConfigs));
        return group;
    }

    /**
     * The configs this one falls back to when rate-limited: every other config
     * that ends at a chat model, an alias counting by its target. A stored name
     * that no longer qualifies stays, marked, rather than vanishing on the next save.
     */
    private static UiField fallbackModelsField(LlmConfig config, List<LlmConfig> allConfigs) {
        List<String> current = config == null ? List.of() : config.fallbackModels();
        List<LlmConfig> configs = allConfigs == null ? List.of() : allConfigs;
        java.util.Map<String, LlmConfig> byName = new java.util.HashMap<>();
        for (LlmConfig c : configs) byName.putIfAbsent(c.name(), c);
        java.util.LinkedHashMap<String, UiField.Option> options = new java.util.LinkedHashMap<>();
        for (LlmConfig other : configs) {
            if (config != null && other.id().equals(config.id())) continue;
            LlmConfig target = resolvedOrNull(other, byName);
            if (target == null || target.type() != LlmConfigType.CHAT) continue;
            if (config != null && target.name().equals(config.name())) continue;
            String label = other.isAlias() ? other.name() + " → " + target.name() : other.name();
            options.put(other.name(), UiField.Option.of(other.name(), label));
        }
        for (String name : current) {
            options.putIfAbsent(name, UiField.Option.of(name, name
                    + (byName.containsKey(name) ? " (not usable as a fallback)" : " (no such config)")));
        }
        return UiField.multiselect("fallbackModels", "Fallback models (on rate limit)",
                        current, List.copyOf(options.values()))
                // Checkboxes whose ticked rows move up and down: the order is the fallback order.
                .orderable()
                .asEditable()
                .hint("Tried top to bottom when this config is rate-limited (HTTP 429) or the provider is "
                        + "overloaded (529), after its own retries are used up. Pick a config at another "
                        + "provider — its limit is a different limit. Nothing picked: the call fails with "
                        + "the rate-limit error.");
    }

    /** The config an alias ends at, or {@code null} for a broken or circular chain. */
    private static LlmConfig resolvedOrNull(LlmConfig config, java.util.Map<String, LlmConfig> byName) {
        try {
            return config.resolveAlias(byName::get);
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /**
     * The config's effective capabilities preselected (declared, else the
     * provider's default; LM Studio's metadata wins over both). Saving pins the set.
     */
    private static UiField capabilitiesField(LlmConfig config, Set<LlmCapability> fromLmStudio) {
        List<UiField.Option> options = Arrays.stream(LlmCapability.values())
                .map(c -> UiField.Option.of(c.name(), c.label()))
                .toList();
        List<String> current;
        String origin;
        if (fromLmStudio != null) {
            current = fromLmStudio.stream().map(Enum::name).toList();
            origin = " Preselected from what LM Studio reports for the model; saving pins it.";
        } else {
            current = config == null ? List.of()
                    : config.effectiveCapabilities().stream().map(Enum::name).toList();
            origin = config == null || config.declaresCapabilities() ? ""
                    : " Not declared yet — the preselection is the " + config.provider() + " default; "
                            + "saving pins it.";
        }
        return UiField.multiselect("capabilities", "Capabilities", current, options)
                .asCheckboxes()
                .asEditable()
                .hint("What the model reads and does. Vision: images sent with a message reach "
                        + "the model as pictures, otherwise as a placeholder line. Documents: the "
                        + "same for PDFs. Tool calling and audio are declarative for now." + origin);
    }

    /**
     * The provider-specific additional parameters for the config type. An empty
     * group still renders, so the swap patch keeps its anchor.
     */
    public static ai.mindconnect.ui.model.UiFieldGroup providerParamsGroup(
            LlmModelProvider provider, ai.mindconnect.llm.management.domain.LlmConfigType type, LlmConfig config) {
        var specs = provider == null
                ? List.<ai.mindconnect.llm.management.domain.AdditionalParamSpec>of()
                : provider.additionalParams(type);
        var group = ai.mindconnect.ui.model.UiFieldGroup.of("llm-provider-params",
                specs.isEmpty() ? null : provider.label() + " parameters");
        if (specs.isEmpty()) group.hidden();
        for (var spec : specs) {
            String value = param(config, spec.key());
            UiField field = switch (spec.kind()) {
                case SELECT -> {
                    List<UiField.Option> options = new java.util.ArrayList<>();
                    options.add(UiField.Option.of("", "(default)"));
                    spec.options().forEach(o -> options.add(UiField.Option.of(o, o)));
                    yield UiField.select(spec.key(), spec.label(), value, options);
                }
                case NUMBER -> UiField.number(spec.key(), spec.label(),
                        value.isEmpty() ? null : Double.valueOf(value));
                case BOOLEAN -> UiField.bool(spec.key(), spec.label(), Boolean.parseBoolean(value));
                case TEXT -> UiField.text(spec.key(), spec.label(), value.isEmpty() ? null : value);
            };
            group.field(field.asEditable().hint(spec.hint()));
        }
        return group;
    }

    /**
     * The delegation target. Hidden, not removed, in provider mode, so the swap
     * patch has its anchor and the value survives.
     */
    public static ai.mindconnect.ui.model.UiFieldGroup aliasGroup(
            boolean isAlias, String delegatesTo, ai.mindconnect.llm.management.domain.LlmConfigId selfId, List<LlmConfig> allConfigs) {
        var group = ai.mindconnect.ui.model.UiFieldGroup.of("llm-alias-cfg", null);
        List<UiField.Option> delegateOptions = allConfigs.stream()
                .filter(c -> selfId == null || !c.id().equals(selfId))
                .map(c -> UiField.Option.of(c.name(), c.name()))
                .toList();
        group.field(UiField.select("delegatesTo", "Delegates To", delegatesTo, delegateOptions)
                .asEditable()
                .hint("The target LLM config this alias points at"));
        return isAlias ? group : group.hidden();
    }

    /**
     * The provider-config fields, hidden in alias mode. Changing the base URL or
     * the API key reloads the model list; LM Studio has no API-key field, a
     * local server takes no key.
     */
    public static ai.mindconnect.ui.model.UiFieldGroup baseGroup(
            BaseSetting baseSetting, String formId, ai.mindconnect.llm.management.domain.LlmConfigId configId,
            ModelChoice modelChoice) {
        String type = baseSetting.type();
        String provider = baseSetting.provider();
        String model = baseSetting.model();
        String baseUrl = baseSetting.baseUrl();
        String apiKey = baseSetting.apiKey();
        var group = ai.mindconnect.ui.model.UiFieldGroup.of("llm-base-cfg", null);
        LlmModelProvider picked = parseProvider(provider);
        boolean isLmStudio = picked == StandardLlmModelProvider.LM_STUDIO;
        baseUrl = baseUrlOrDefault(picked, baseUrl);
        LlmConfigType configType = parseType(type);
        // A new config starts with a blank provider: nobody chose one yet.
        List<UiField.Option> providerOptions = new ArrayList<>();
        if (provider == null) providerOptions.add(UiField.Option.of("", "— pick a provider —"));
        Arrays.stream(StandardLlmModelProvider.values())
                .map(p -> UiField.Option.of(p.name(), p.label()))
                .forEach(providerOptions::add);
        String swapUrl = swapUrl(formId, configId);
        group.field(UiField.select("type", "Type",
                        type == null ? LlmConfigType.CHAT.name() : type,
                        Arrays.stream(LlmConfigType.values())
                                .map(t -> UiField.Option.of(t.name(), t.label()))
                                .toList())
                        .asEditable()
                        .hint("Embedding models turn text into vectors (vector stores / semantic "
                                + "search); speech-to-text models turn a recording into text. "
                                + "Neither has sampling settings, and Test does the matching thing "
                                + "instead of chatting.")
                        .onChange(UiTrigger.api("POST", swapUrl, formId)))
                .field(UiField.select("provider", "Provider", provider == null ? "" : provider, providerOptions)
                        .asEditable().asRequired()
                        // reason=provider lets the swap replace the old provider's endpoint.
                        .onChange(UiTrigger.api("POST", swapUrl + "&reason=provider", formId)))
                .field(modelField(model, modelChoice, configType, swapUrl, formId));
        if (isLmStudio) {
            group.field(UiField.text("baseUrl", "Base URL", baseUrl)
                    .asEditable()
                    .hint("The LM Studio server. Its models are read from " + baseUrl
                            + "/api/v0/models — change the URL to reload the list.")
                    .onChange(UiTrigger.api("POST", swapUrl, formId)));
        } else {
            boolean listable = ProviderModelCatalog.supports(picked);
            group.field(UiField.text("baseUrl", "Base URL", baseUrl)
                            .asEditable()
                            .hint(baseUrlHint(picked, listable))
                            .onChange(UiTrigger.api("POST", swapUrl, formId)))
                    .field(apiKeyField(apiKey, formId, configId,
                            listable && ProviderModelCatalog.needsApiKey(picked) ? swapUrl : null));
        }
        return group;
    }

    /** Prefilled with the provider's endpoint, so an admin need not know where its API lives. */
    static String baseUrlOrDefault(LlmModelProvider provider, String baseUrl) {
        if (baseUrl != null && !baseUrl.isBlank()) return baseUrl;
        return provider == null ? null : provider.defaultBaseUrl();
    }

    private static String baseUrlHint(LlmModelProvider provider, boolean listable) {
        if (provider == null) return "Filled in once a provider is picked; override it for a proxy.";
        if (provider.defaultBaseUrl() == null) {
            return "Your Azure resource, e.g. https://my-resource.openai.azure.com";
        }
        return "The provider's endpoint, prefilled — change it for a proxy or a compatible host."
                + (listable ? " The model list is read from it." : "");
    }

    /**
     * A dropdown of the provider's models that fit the config type, a text field
     * when nobody can be asked. A stored model no longer listed stays selectable,
     * and a failed listing's reason goes into the hint rather than an empty dropdown.
     */
    static UiField modelField(String model, ModelChoice modelChoice, LlmConfigType type,
                              String swapUrl, String formId) {
        if (modelChoice == null || modelChoice.isEmpty()) {
            return plainModelField(model, type);
        }
        if (modelChoice.lmStudio() != null) {
            return lmStudioModelField(model, modelChoice.lmStudio(), type, swapUrl, formId);
        }
        return remoteModelField(model, modelChoice.remote(), type, swapUrl, formId);
    }

    /** No catalog to offer: the id is typed, with an example for the config type. */
    private static UiField plainModelField(String model, LlmConfigType type) {
        return UiField.text("model", "Model", model)
                .asEditable()
                .hint(type == LlmConfigType.SPEECH_TO_TEXT
                        ? "e.g. whisper-1, gpt-4o-transcribe, gpt-4o-mini-transcribe"
                        : "e.g. gpt-4o, gpt-5, claude-sonnet-4-6");
    }

    /** A model the provider does not list — kept as an option so a save cannot drop it. */
    private static UiField.Option keptModel(String model, String why) {
        return UiField.Option.of(model, model + " (" + why + ")");
    }

    private static UiField lmStudioModelField(String model, ModelListing<LmStudioModel> lmStudio,
                                              LlmConfigType type, String swapUrl, String formId) {
        if (!lmStudio.available()) {
            return UiField.text("model", "Model", model)
                    .asEditable()
                    .hint("LM Studio at " + lmStudio.baseUrl() + " did not answer (" + lmStudio.error()
                            + "). Type the model id, or start LM Studio and re-enter the Base URL "
                            + "to load the list.");
        }
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "— pick a model —"));
        boolean listed = false;
        for (LmStudioModel m : lmStudio.models()) {
            if (!m.appliesTo(type)) continue;
            options.add(UiField.Option.of(m.id(), m.label()));
            listed |= m.id().equals(model);
        }
        boolean hasModel = model != null && !model.isBlank();
        if (hasModel && !listed) options.add(keptModel(model, "not installed in LM Studio"));
        String hint = options.size() == 1
                ? "LM Studio at " + lmStudio.baseUrl() + " lists no " + what(type) + " models."
                : "Installed in LM Studio at " + lmStudio.baseUrl()
                        + ". Picking a model fills in its context window below.";
        return UiField.select("model", "Model", hasModel ? model : "", options)
                .asEditable()
                .hint(hint)
                .onChange(UiTrigger.api("POST", swapUrl + "&reason=model", formId));
    }

    private static UiField remoteModelField(String model, ModelListing<ProviderModelCatalog.Model> catalog,
                                            LlmConfigType type, String swapUrl, String formId) {
        boolean hasModel = model != null && !model.isBlank();
        if (!catalog.available()) {
            return UiField.text("model", "Model", model)
                    .asEditable()
                    .hint("The model list could not be read from " + catalog.baseUrl()
                            + " (" + catalog.error() + "). Type the model id — or fix the "
                            + "Base URL / API key above and the list loads.");
        }
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "— pick a model —"));
        boolean listed = false;
        for (ProviderModelCatalog.Model m : catalog.models()) {
            if (!m.appliesTo(type)) continue;
            options.add(UiField.Option.of(m.id(), m.label()));
            listed |= m.id().equals(model);
        }
        if (hasModel && !listed) options.add(keptModel(model, "not in the provider's list"));
        String hint = options.size() == 1
                ? catalog.baseUrl() + " lists no " + what(type) + " models."
                : "Served by " + catalog.baseUrl() + " right now.";
        return UiField.select("model", "Model", hasModel ? model : "", options)
                .asEditable()
                .hint(hint)
                .onChange(UiTrigger.api("POST", swapUrl + "&reason=model", formId));
    }

    /** The config type in the words a model list uses. */
    private static String what(LlmConfigType type) {
        return type.label().toLowerCase(Locale.ROOT);
    }

    /** The form's provider select as an enum; missing or unknown reads as none. */
    static LlmModelProvider parseProvider(String provider) {
        if (provider == null || provider.isBlank()) return null;
        try {
            return LlmModelProvider.of(provider);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The form's type value as an enum; anything unknown reads as chat. */
    private static LlmConfigType parseType(String type) {
        if (type == null || type.isBlank()) return LlmConfigType.CHAT;
        try {
            return LlmConfigType.valueOf(type);
        } catch (IllegalArgumentException e) {
            return LlmConfigType.CHAT;
        }
    }

    /** Hidden, not removed: the fields stay in the DOM. */
    public static ai.mindconnect.ui.model.UiFieldGroup withHiddenIf(
            boolean hide, ai.mindconnect.ui.model.UiFieldGroup group) {
        return hide ? group.<ai.mindconnect.ui.model.UiFieldGroup>hidden() : group;
    }

    /** Public: the swap patch rebuilds it when a picked model names a config that has no name yet. */
    public static UiField nameField(String name) {
        return UiField.text("name", "Name", name).asEditable().asRequired();
    }

    /**
     * The model id's last path segment: config names travel in URLs and agent
     * definitions, where a slash would get in the way.
     */
    public static String suggestedName(String modelId) {
        if (modelId == null || modelId.isBlank()) return null;
        String id = modelId.trim();
        int slash = id.lastIndexOf('/');
        String name = slash >= 0 && slash < id.length() - 1 ? id.substring(slash + 1) : id;
        return name.isBlank() ? null : name;
    }

    @Override
    public UiForm render() {
        boolean isNew = config == null;
        boolean isAlias = !isNew && config.isAlias();
        ai.mindconnect.llm.management.domain.LlmConfigId configId = isNew ? null : config.id();

        return UiForm.of(id(), isNew ? "New LLM Config" : "Edit LLM Config: " + config.name())
                .field(nameField(isNew ? null : config.name()))
                // Outside the swapped groups; the save is refused if the config was saved since.
                .field(UiField.hidden("version",
                        isNew || config.version() == null ? "0" : config.version().toString()))
                .field(UiField.bool("isAlias", "Is Alias", isAlias)
                        .asEditable()
                        .hint("If set, this config just points at another config by name — handy for a swappable 'default'")
                        .onChange(UiTrigger.api("POST", swapUrl(id(), configId), id())))
                .content(aliasGroup(isAlias, isNew ? null : config.delegatesTo(), configId, allConfigs))
                .content(withHiddenIf(isAlias, baseGroup(new BaseSetting(
                        isNew ? null : config.type().name(),
                        isNew || config.provider() == null ? null : config.provider().id(),
                        isNew ? null : config.model(),
                        isNew ? null : config.baseUrl(),
                        isNew ? null : config.apiKey()),
                        id(), configId, modelChoice)))
                .content(withHiddenIf(isAlias,
                        typeGroup(isNew ? LlmConfigType.CHAT : config.type(), config, null, allConfigs)))
                .content(withHiddenIf(isAlias, providerParamsGroup(
                        isNew ? null : config.provider(),
                        isNew ? ai.mindconnect.llm.management.domain.LlmConfigType.CHAT : config.type(),
                        config)))
                .action(UiAction.primary("save", "Save").icon("save")
                        .dispatch(isNew ? "POST" : "PUT",
                                  isNew ? "/admin/api/llm-configs"
                                        : "/admin/api/llm-configs/" + config.id().value(),
                                  id()))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .dispatch("GET", "/admin/api/llm-configs"))
                .link(UiLink.of("back", "/admin/llm-configs", "← Back to LLM Configs"));
    }

    private static String param(LlmConfig config, String key) {
        if (config == null || config.additionalParams() == null) return "";
        Object v = config.additionalParams().get(key);
        return v == null ? "" : v.toString();
    }

    /** Existing retry int value if a policy is set, else the placeholder default. */
    private static int retryInt(LlmConfig config,
                                java.util.function.ToIntFunction<LlmConfig> get, int dflt) {
        return (config != null && config.retry() != null) ? get.applyAsInt(config) : dflt;
    }

    /** Existing retry long value if a policy is set, else the placeholder default. */
    private static long retryLong(LlmConfig config,
                                  java.util.function.ToLongFunction<LlmConfig> get, long dflt) {
        return (config != null && config.retry() != null) ? get.applyAsLong(config) : dflt;
    }
}

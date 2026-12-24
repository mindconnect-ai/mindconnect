package ai.mindconnect.agent.api.service.llm;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

/**
 * Asks a provider which models it serves, for a stored config or for one that is still being filled in. The
 * stored key is resolved here and never answered, and it is sent to no base URL but the stored config's own.
 */
public final class LlmModelApiService {

    static final String NOT_LISTED = "This provider's models cannot be listed";

    private final LlmConfigService llmConfigService;
    private final ManagementRuntime runtime;
    private final ModelListingProbe providerListing;
    private final LmStudioModelCatalog lmStudioCatalog;

    public LlmModelApiService(LlmConfigService llmConfigService, ManagementRuntime runtime, OkHttpClient httpClient,
                              ObjectMapper json) {
        this.llmConfigService = llmConfigService;
        this.runtime = runtime;
        this.providerListing = new ModelListingProbe(new ProviderModelCatalog(httpClient, json),
                runtime.get(SecretResolver.class));
        this.lmStudioCatalog = new LmStudioModelCatalog(httpClient, json);
    }

    /** The models the provider of the stored config serves. */
    public LlmModelListingView getModels(LlmConfigId configId) {
        LlmConfig config = stored(configId);
        if (config.provider() == StandardLlmModelProvider.LM_STUDIO) {
            return LlmModelListingView.ofLmStudio(lmStudioCatalog.fetch(config.baseUrl()));
        }
        if (config.isAlias() || !ProviderModelCatalog.supports(config.provider())) {
            return LlmModelListingView.notListed(config.baseUrl(), NOT_LISTED);
        }
        return LlmModelListingView.ofProvider(providerListing.stored(config));
    }

    /**
     * The models a provider serves as {@code query} describes it, before anything is saved. It makes the server
     * call a base URL the caller names, so only who manages the namespace, and so sets up its configs, may ask.
     */
    public LlmModelListingView findModels(LlmModelQuery query) {
        LlmModelProvider provider = query.provider();
        if (provider == null) {
            throw new IllegalArgumentException("A provider is needed to list its models");
        }
        runtime.accessGuard().require(AccessAction.MANAGE,
                AccessResource.Namespace.of(runtime.scope().namespace().value()));
        if (provider == StandardLlmModelProvider.LM_STUDIO) {
            return LlmModelListingView.ofLmStudio(lmStudioCatalog.fetch(query.baseUrl()));
        }
        if (!ProviderModelCatalog.supports(provider)) {
            return LlmModelListingView.notListed(query.baseUrl(), NOT_LISTED);
        }
        LlmConfig stored = query.configId() == null ? null : stored(LlmConfigId.of(query.configId()));
        return LlmModelListingView.ofProvider(providerListing.submitted(provider, query.baseUrl(), query.apiKey(),
                LlmConfig.MASKED_API_KEY.equals(query.apiKey()), stored));
    }

    private LlmConfig stored(LlmConfigId configId) {
        return llmConfigService.findConfig(configId)
                .orElseThrow(() -> new NotFoundException("There is no LLM config " + configId.value()));
    }
}

package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent.ModelChoices;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;

/**
 * Where the LLM config form finds the models it offers: an LM Studio server's own list, or the listing a
 * provider publishes, asked as {@link ModelListingProbe} allows.
 */
public record LlmModelCatalogs(LmStudioModelCatalog lmStudio, ModelListingProbe listing) {

    /**
     * The model list to open the edit form with: LM Studio's catalog for an LM
     * Studio config, the provider's own listing for anything that publishes
     * one, nothing for an alias or Azure OpenAI.
     */
    ModelChoices choicesFor(LlmConfig config) {
        if (config.isAlias()) return ModelChoices.none();
        if (config.provider() == StandardLlmModelProvider.LM_STUDIO) {
            return ModelChoices.ofLmStudio(lmStudio.fetch(config.baseUrl()));
        }
        if (!ProviderModelCatalog.supports(config.provider())) return ModelChoices.none();
        return ModelChoices.ofRemote(listing.stored(config));
    }
}

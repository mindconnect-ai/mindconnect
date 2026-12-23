package ai.mindconnect.agent.api.service.llm;

import java.util.List;

import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModel;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The models a provider serves at {@code baseUrl}, to choose a config's model from. A provider that could not be
 * asked is an answer too: {@code available} false with the {@code error} and no models. A model's {@code type}
 * is absent where the provider does not say what it is for; {@code loaded} is known for LM Studio only.
 */
public record LlmModelListingView(String baseUrl, boolean available, String error, List<Model> models) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Model(String id, String label, LlmConfigType type, Integer contextWindowTokens, Boolean loaded) {
    }

    static LlmModelListingView ofProvider(ModelListing<ProviderModelCatalog.Model> listing) {
        return new LlmModelListingView(listing.baseUrl(), listing.available(), listing.error(),
                listing.models().stream().map(model -> new Model(model.id(), model.label(), model.type(),
                        model.contextWindowTokens(), null)).toList());
    }

    static LlmModelListingView ofLmStudio(ModelListing<LmStudioModel> listing) {
        return new LlmModelListingView(listing.baseUrl(), listing.available(), listing.error(),
                listing.models().stream().map(model -> new Model(model.id(), model.displayName(),
                        model.kind() == LmStudioModel.Kind.EMBEDDING ? LlmConfigType.EMBEDDING : LlmConfigType.CHAT,
                        model.effectiveContextLength(), model.loaded())).toList());
    }

    static LlmModelListingView notListed(String baseUrl, String why) {
        return new LlmModelListingView(baseUrl, false, why, List.of());
    }
}

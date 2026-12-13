package ai.mindconnect.llm.model.catalog;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.port.out.SecretResolver;

import java.util.List;
import java.util.Map;

/**
 * The model list of an LLM config form: which key it is asked with and where it is sent.
 * A {@code ${VAR}} or {@code enc:} value typed into the form is never resolved; a saved
 * config's key goes only to its own base URL.
 */
public final class ModelListingProbe {

    public static final String STORED_KEY_ELSEWHERE = "The saved key is only sent to the saved base URL."
            + " Enter the key again to list the models at this one.";
    public static final String NOT_RESOLVED = "A ${VAR} or an encrypted key is only resolved for a saved config."
            + " Save it first, or type the key itself to list the models.";

    private final ProviderModelCatalog catalog;
    private final SecretResolver secretResolver;

    public ModelListingProbe(ProviderModelCatalog catalog, SecretResolver secretResolver) {
        this.catalog = catalog;
        this.secretResolver = secretResolver;
    }

    public ModelListing<ProviderModelCatalog.Model> stored(LlmConfig config) {
        LlmConfig resolved;
        try {
            resolved = secretResolver.resolve(probe(config.provider(), config.baseUrl(), config.apiKey()));
        } catch (RuntimeException undecryptableKey) {
            return ModelListing.unavailable(config.baseUrl(), undecryptableKey.getMessage());
        }
        return catalog.fetch(resolved);
    }

    public ModelListing<ProviderModelCatalog.Model> submitted(LlmModelProvider provider, String baseUrl, String apiKey,
                                                             boolean keyMasked, LlmConfig stored) {
        if (keyMasked) {
            if (stored == null || !stored.sendsTo(provider, baseUrl)) {
                return ModelListing.unavailable(baseUrl, STORED_KEY_ELSEWHERE);
            }
            return stored(probe(provider, stored.baseUrl(), stored.apiKey()));
        }
        if (EnvVarResolver.containsPlaceholder(apiKey) || EnvVarResolver.containsPlaceholder(baseUrl)
                || (apiKey != null && apiKey.startsWith(SecretCipher.ENC))) {
            return ModelListing.unavailable(baseUrl, NOT_RESOLVED);
        }
        return catalog.fetch(probe(provider, baseUrl, apiKey));
    }

    private static LlmConfig probe(LlmModelProvider provider, String baseUrl, String apiKey) {
        return new LlmConfig(LlmConfigId.random(), "probe", provider, null, baseUrl, apiKey,
                0, 0, Map.of(), null, false, null, null, null, LlmConfigType.CHAT, null, List.of(), null);
    }
}

package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.adapter.env.LlmConfigResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.model.catalog.ModelListing;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;

import java.util.List;
import java.util.Map;

/**
 * Which key the LLM config form's model list is asked with, and where it is sent.
 *
 * <p>The form is a request anybody who may edit a config can shape. A {@code ${VAR}} or an
 * {@code enc:} value in it is therefore never expanded or decrypted — the listing would carry the
 * server's variable or another config's secret to a base URL of the sender's choosing. A saved
 * config is listed as a call through it would be made; its key, behind the form's mask, goes only
 * to its own base URL.
 */
final class ModelListingProbe {

    static final String STORED_KEY_ELSEWHERE = "The saved key is only sent to the saved base URL."
            + " Enter the key again to list the models at this one.";
    static final String NOT_RESOLVED = "A ${VAR} or an encrypted key is only resolved for a saved config."
            + " Save it first, or type the key itself to list the models.";

    private final ProviderModelCatalog catalog;
    private final EnvVarResolver environment;
    private final EncryptionHelper encryption;

    ModelListingProbe(ProviderModelCatalog catalog, EnvVarResolver environment, EncryptionHelper encryption) {
        this.catalog = catalog;
        this.environment = environment;
        this.encryption = encryption;
    }

    /** A saved config's listing: {@code ${VAR}} expanded and {@code enc:} decrypted, as before a call. */
    ModelListing<ProviderModelCatalog.Model> stored(LlmConfig config) {
        LlmConfig asked = probe(config.provider(), config.baseUrl(), config.apiKey());
        try {
            asked = LlmConfigResolver.resolved(asked, environment, encryption);
        } catch (RuntimeException e) {
            // A key that cannot be decrypted (a rotated secret) must not take down the form:
            // the listing simply fails and says why.
            return ModelListing.unavailable(config.baseUrl(), e.getMessage());
        }
        return catalog.fetch(asked);
    }

    /**
     * The listing for what the form holds: the mask stands for {@code stored}'s key, which is asked
     * only at {@code stored}'s base URL; anything else is sent as typed, or not at all.
     *
     * @param stored the saved config the form edits; null for a new one
     */
    ModelListing<ProviderModelCatalog.Model> submitted(LlmModelProvider provider, String baseUrl, String apiKey,
                                                      LlmConfig stored) {
        if (LlmConfigForm.MASKED_KEY.equals(apiKey)) {
            if (stored == null || !LlmConfigForm.sameHost(provider, baseUrl, stored)) {
                return ModelListing.unavailable(baseUrl, STORED_KEY_ELSEWHERE);
            }
            return stored(probe(provider, stored.baseUrl(), stored.apiKey()));
        }
        if (EnvVarResolver.containsPlaceholder(apiKey) || EnvVarResolver.containsPlaceholder(baseUrl)
                || (apiKey != null && apiKey.startsWith(EncryptionHelper.ENC))) {
            return ModelListing.unavailable(baseUrl, NOT_RESOLVED);
        }
        return catalog.fetch(probe(provider, baseUrl, apiKey));
    }

    private static LlmConfig probe(LlmModelProvider provider, String baseUrl, String apiKey) {
        return new LlmConfig(LlmConfigId.random(), "probe", provider, null, baseUrl, apiKey,
                0, 0, Map.of(), null, false, null, null, null, LlmConfigType.CHAT, null, List.of(), null);
    }
}

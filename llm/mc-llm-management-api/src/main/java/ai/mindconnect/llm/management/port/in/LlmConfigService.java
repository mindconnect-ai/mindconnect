package ai.mindconnect.llm.management.port.in;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

import java.util.List;
import java.util.Optional;

/**
 * The LLM configs of the current namespace, read and changed so that every way in — a screen, the
 * REST API, a command line — leaves the same state behind: the prices of a config follow its name,
 * and an LM Studio config never carries another provider's secret to a local server.
 */
public interface LlmConfigService {

    /**
     * What an LM Studio config stores as its key. LM Studio takes no key, and the OpenAI-compatible
     * chat model still sends a bearer header, so it sends this.
     */
    String LM_STUDIO_KEY = "lm-studio";

    /** Why a masked key is not kept: the stored key goes only to the stored base URL. */
    String KEY_FOR_NEW_BASE_URL = "Enter the key again for a new base URL.";

    /** Every config, ordered by name, then id. */
    List<LlmConfig> getConfigs();

    Optional<LlmConfig> findConfig(LlmConfigId id);

    /** The config of this name — an alias as it is, not followed. */
    Optional<LlmConfig> findConfig(String name);

    /**
     * Like {@link #findConfig(String)}, but follows an alias to the concrete config behind it — what a
     * caller that reads the model, the provider or the context window needs.
     *
     * @throws IllegalStateException if the alias chain is broken, circular, or too deep
     */
    Optional<LlmConfig> findResolvedConfig(String name);

    /**
     * Saves a new or changed config under its id. A renamed config takes its prices along; an LM
     * Studio config without a key gets the one it had as an LM Studio config, or {@link #LM_STUDIO_KEY};
     * a config whose key is {@link LlmConfig#MASKED_API_KEY} keeps the key it is stored with, but only for
     * the base URL it is stored with ({@link LlmConfig#sendsTo}).
     *
     * @throws ai.mindconnect.common.StaleVersionException when the config was saved since the version given
     * @throws IllegalArgumentException with {@link #KEY_FOR_NEW_BASE_URL} for the masked key and a new base URL
     */
    LlmConfig save(LlmConfig config);

    /**
     * Deletes the config and its prices, so a later config of the same name starts unpriced.
     *
     * @return false when there is no such config
     */
    boolean delete(LlmConfigId id);

    /**
     * The key a config is stored with: the one given, except for an LM Studio config that names none —
     * it keeps the key it had as an LM Studio config (a placeholder, say), and one that was another
     * provider's before gets {@link #LM_STUDIO_KEY} instead of that provider's secret.
     *
     * @param existing the config as stored; {@code null} for a new one
     */
    static String storedKey(LlmConfig existing, LlmModelProvider provider, String given) {
        if (provider != StandardLlmModelProvider.LM_STUDIO || (given != null && !given.isBlank())) {
            return given;
        }
        String kept = existing != null && existing.provider() == StandardLlmModelProvider.LM_STUDIO ? existing.apiKey() : null;
        return kept == null || kept.isBlank() ? LM_STUDIO_KEY : kept;
    }
}

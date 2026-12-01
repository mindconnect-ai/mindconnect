package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

import java.util.Objects;
import java.util.Optional;

/**
 * Saving and deleting LLM configs with what has to happen alongside, so that
 * every way in — a screen, the REST API, a command line — leaves the same
 * state behind: the prices of a config follow its name, and an LM Studio
 * config never carries another provider's secret to a local server.
 */
public class LlmConfigService {

    /**
     * What an LM Studio config stores as its key. LM Studio takes no key, and
     * the OpenAI-compatible chat model still sends a bearer header — so it sends
     * this, as the bundled configs always have.
     */
    public static final String LM_STUDIO_KEY = "lm-studio";

    private final LlmConfigRepository llmConfigRepository;
    private final LlmPriceService llmPriceService;

    /** @param llmPriceService the configs' prices; {@code null} on a host that keeps none */
    public LlmConfigService(LlmConfigRepository llmConfigRepository, LlmPriceService llmPriceService) {
        this.llmConfigRepository = Objects.requireNonNull(llmConfigRepository, "llmConfigRepository");
        this.llmPriceService = llmPriceService;
    }

    /** The configs' prices; empty on a host that keeps none. */
    public Optional<LlmPriceService> prices() {
        return Optional.ofNullable(llmPriceService);
    }

    /**
     * Saves a new or changed config under its id. A renamed config takes its
     * prices along; an LM Studio config without a key gets the one it had as
     * an LM Studio config, or {@link #LM_STUDIO_KEY}.
     *
     * @throws ai.mindconnect.common.StaleVersionException when the config was saved since the version given
     */
    public LlmConfig save(LlmConfig config) {
        LlmConfig existing = llmConfigRepository.findById(config.id()).orElse(null);
        LlmConfig saved = config.isAlias() ? config
                : config.withApiKey(storedKey(existing, config.provider(), config.apiKey()));
        llmConfigRepository.save(saved);
        if (llmPriceService != null && existing != null) {
            llmPriceService.configRenamed(existing.name(), saved.name());
        }
        return saved;
    }

    /**
     * Deletes the config and its prices, so a later config of the same name starts unpriced.
     *
     * @return false when there is no such config
     */
    public boolean delete(LlmConfigId id) {
        LlmConfig existing = llmConfigRepository.findById(id).orElse(null);
        if (existing == null) {
            return false;
        }
        llmConfigRepository.deleteById(id);
        if (llmPriceService != null) {
            llmPriceService.configDeleted(existing.name());
        }
        return true;
    }

    /**
     * The key a config is stored with: the one given, except for an LM Studio
     * config that names none — it keeps the key it had as an LM Studio config
     * (a placeholder, say), and one that was another provider's before gets
     * {@link #LM_STUDIO_KEY} instead of that provider's secret.
     *
     * @param existing the config as stored; {@code null} for a new one
     */
    public static String storedKey(LlmConfig existing, LlmModelProvider provider, String given) {
        if (provider != StandardLlmModelProvider.LM_STUDIO || (given != null && !given.isBlank())) {
            return given;
        }
        String kept = existing != null && existing.provider() == StandardLlmModelProvider.LM_STUDIO ? existing.apiKey() : null;
        return kept == null || kept.isBlank() ? LM_STUDIO_KEY : kept;
    }
}

package ai.mindconnect.llm.management.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmPrice;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The {@link LlmConfigService} over the stores: a config's prices follow its name. */
public class DefaultLlmConfigService implements LlmConfigService {

    private final LlmConfigRepository llmConfigRepository;
    private final LlmPriceRepository llmPriceRepository;

    public DefaultLlmConfigService(LlmConfigRepository llmConfigRepository, LlmPriceRepository llmPriceRepository) {
        this.llmConfigRepository = Objects.requireNonNull(llmConfigRepository, "llmConfigRepository");
        this.llmPriceRepository = Objects.requireNonNull(llmPriceRepository, "llmPriceRepository");
    }

    @Override
    public List<LlmConfig> getConfigs() {
        return llmConfigRepository.findAll();
    }

    @Override
    public Optional<LlmConfig> findConfig(LlmConfigId id) {
        return llmConfigRepository.findById(id);
    }

    @Override
    public Optional<LlmConfig> findConfig(String name) {
        return llmConfigRepository.findByName(name);
    }

    @Override
    public Optional<LlmConfig> findResolvedConfig(String name) {
        return llmConfigRepository.findResolvedByName(name);
    }

    @Override
    public LlmConfig save(LlmConfig config) {
        LlmConfig existing = llmConfigRepository.findById(config.id()).orElse(null);
        boolean masked = LlmConfig.MASKED_API_KEY.equals(config.apiKey());
        if (masked && existing != null && existing.apiKey() != null && !config.isAlias()
                && !existing.sendsTo(config.provider(), config.baseUrl())) {
            // The stored key would go with the next call to a host it was never meant for.
            throw new IllegalArgumentException(LlmConfigService.KEY_FOR_NEW_BASE_URL);
        }
        String given = masked ? existing == null ? null : existing.apiKey() : config.apiKey();
        LlmConfig saved = config.isAlias() ? config
                : config.withApiKey(LlmConfigService.storedKey(existing, config.provider(), given));
        llmConfigRepository.save(saved);
        if (existing != null && !existing.name().equals(saved.name())) {
            for (LlmPrice price : llmPriceRepository.findByConfigName(existing.name())) {
                llmPriceRepository.save(price.withConfigName(saved.name()));
            }
        }
        return saved;
    }

    @Override
    public boolean delete(LlmConfigId id) {
        LlmConfig existing = llmConfigRepository.findById(id).orElse(null);
        if (existing == null) {
            return false;
        }
        llmConfigRepository.deleteById(id);
        for (LlmPrice price : llmPriceRepository.findByConfigName(existing.name())) {
            llmPriceRepository.deleteById(price.id());
        }
        return true;
    }
}

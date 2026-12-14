package ai.mindconnect.agent.api.service.llm;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.llm.management.domain.AdditionalParamSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

/**
 * The LLM configs as the REST API serves them. Configs are read and saved through the {@link LlmConfigService} the
 * host hands its doors, which asks the access policy; a key never comes back: a config is answered with
 * {@link LlmConfig#MASKED_API_KEY} where it has one. A config the application's configuration states is read like a
 * stored one; changing it is a {@link ConflictException} {@link ApiError.Code#READ_ONLY READ_ONLY}. A config is
 * tested by the {@link LlmConfigTestService}.
 */
public class LlmConfigApiService {

    private final LlmConfigService llmConfigService;
    private final LlmConfigTestService tester;

    public LlmConfigApiService(LlmConfigService llmConfigService, LlmConfigTestService tester) {
        this.llmConfigService = llmConfigService;
        this.tester = tester;
    }

    /** One provider with the additional-parameter fields its chat model understands. */
    public record ProviderInfo(String name, List<AdditionalParamSpec> additionalParams) {}

    /** Every supported provider, with the keys its chat model reads from a config's additional parameters. */
    public List<ProviderInfo> getProviders() {
        return Arrays.stream(StandardLlmModelProvider.values())
                .map(provider -> new ProviderInfo(provider.name(), provider.additionalParams())).toList();
    }

    /** Every config the caller may read, the key masked. */
    public List<LlmConfig> getConfigs() {
        return llmConfigService.getConfigs().stream().map(LlmConfig::withMaskedApiKey).toList();
    }

    /** The config, the key masked; empty where the caller may not read it or there is none. */
    public Optional<LlmConfig> findConfig(LlmConfigId id) {
        return llmConfigService.findConfig(id).map(LlmConfig::withMaskedApiKey);
    }

    /**
     * Saves the config under its id, as a UI save does: the masked key keeps the stored one.
     *
     * @throws IllegalArgumentException for a config the service refuses, such as the masked key at a new base URL
     * @throws ConflictException        READ_ONLY for a config of the application's configuration
     */
    public void save(LlmConfig config) {
        changing(() -> llmConfigService.save(config));
    }

    /**
     * Deletes the config, and its prices with it.
     *
     * @return whether there was one to delete
     * @throws ConflictException READ_ONLY for a config of the application's configuration
     */
    public boolean delete(LlmConfigId id) {
        return changing(() -> llmConfigService.delete(id));
    }

    /** {@link LlmConfigTestService#test} for the config of that id; empty where the caller may not read it. */
    public Optional<LlmConfigTestService.Result> test(LlmConfigId id, String message) {
        return llmConfigService.findConfig(id).map(config -> tester.test(config, message));
    }

    /** A config of the application's configuration is changed where it is written, not here. */
    private static <T> T changing(Supplier<T> change) {
        try {
            return change.get();
        } catch (UnsupportedOperationException readOnly) {
            throw new ConflictException(ApiError.Code.READ_ONLY, readOnly.getMessage());
        }
    }
}

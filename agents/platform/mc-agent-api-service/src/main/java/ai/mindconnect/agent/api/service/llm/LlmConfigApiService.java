package ai.mindconnect.agent.api.service.llm;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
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
 * tested by the runtime's {@link LlmConfigTestService} once it is found.
 */
public class LlmConfigApiService {

    private final LlmConfigService llmConfigService;
    private final ManagementRuntime runtime;

    public LlmConfigApiService(LlmConfigService llmConfigService, ManagementRuntime runtime) {
        this.llmConfigService = llmConfigService;
        this.runtime = runtime;
    }

    public record ProviderInfo(String name, List<AdditionalParamSpec> additionalParams) {}

    public List<ProviderInfo> getProviders() {
        return Arrays.stream(StandardLlmModelProvider.values())
                .map(provider -> new ProviderInfo(provider.name(), provider.additionalParams())).toList();
    }

    public List<LlmConfig> getConfigs() {
        return llmConfigService.getConfigs().stream().map(LlmConfig::withMaskedApiKey).toList();
    }

    public Optional<LlmConfig> findConfig(LlmConfigId id) {
        return llmConfigService.findConfig(id).map(LlmConfig::withMaskedApiKey);
    }

    public void save(LlmConfig config) {
        changing(() -> llmConfigService.save(config));
    }

    public boolean delete(LlmConfigId id) {
        return changing(() -> llmConfigService.delete(id));
    }

    public Optional<LlmConfigTestService.Result> test(LlmConfigId id, String message) {
        return llmConfigService.findConfig(id)
                .map(config -> runtime.get(LlmConfigTestService.class).test(config, message));
    }

    private static <T> T changing(Supplier<T> change) {
        try {
            return change.get();
        } catch (UnsupportedOperationException readOnly) {
            throw new ConflictException(ApiError.Code.READ_ONLY, readOnly.getMessage());
        }
    }
}

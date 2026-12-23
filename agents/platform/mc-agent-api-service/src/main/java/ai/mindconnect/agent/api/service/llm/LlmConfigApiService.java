package ai.mindconnect.agent.api.service.llm;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.jackson.MergePatch;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.domain.AdditionalParamSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

/**
 * The LLM configs as the REST API serves them. Configs are read and saved through the {@link LlmConfigService} the
 * host hands its doors, which asks the access policy; a key never comes back: a config is answered with
 * {@link LlmConfig#MASKED_API_KEY} where it has one. A config the application's configuration states is read like a
 * stored one; changing it is a {@link ConflictException} {@link ApiError.Code#READ_ONLY READ_ONLY}. A config is created
 * from a body and changed by a merge patch, as agents and skills are, and answered as stored, with its version. A
 * config is tested by the runtime's {@link LlmConfigTestService} once it is found.
 */
public class LlmConfigApiService {

    private final LlmConfigService llmConfigService;
    private final ManagementRuntime runtime;
    private final MergePatch mergePatch;

    public LlmConfigApiService(LlmConfigService llmConfigService, ManagementRuntime runtime, ObjectMapper json) {
        this.llmConfigService = llmConfigService;
        this.runtime = runtime;
        this.mergePatch = new MergePatch(json);
    }

    /** A provider an LLM config may name, as a config names it ({@code name}), and what more it takes. */
    public record ProviderInfo(LlmModelProvider provider, List<AdditionalParamSpec> additionalParams) {}

    public List<ProviderInfo> getProviders() {
        return Arrays.stream(StandardLlmModelProvider.values())
                .map(provider -> new ProviderInfo(provider, provider.additionalParams())).toList();
    }

    public List<LlmConfig> getConfigs() {
        return llmConfigService.getConfigs().stream().map(LlmConfig::withMaskedApiKey).toList();
    }

    public LlmConfig getConfig(LlmConfigId id) {
        return stored(id).withMaskedApiKey();
    }

    /** A new config from {@code body} in the shape a config is read in; its id and version are the store's. */
    public LlmConfig create(JsonNode body) {
        LlmConfig config = mergePatch.read(body, LlmConfig.class).withId(LlmConfigId.random()).withVersion(null);
        return save(config);
    }

    /**
     * {@code patch} laid over the stored config; the {@code version} it names is the one the change was made from,
     * without one the change is made to the config as stored. A key left out is kept.
     */
    public LlmConfig update(LlmConfigId id, JsonNode patch) {
        Long version = MergePatch.version(patch);
        return save(mergePatch.apply(stored(id), patch, LlmConfig.class).withId(id).withVersion(version));
    }

    public void delete(LlmConfigId id) {
        if (!changing(() -> llmConfigService.delete(id))) throw notFound(id);
    }

    public LlmConfigTestResult test(LlmConfigId id, String message) {
        if (message == null || message.isBlank()) throw DomainException.invalid("A test needs a message");
        return LlmConfigTestResult.of(runtime.get(LlmConfigTestService.class).test(stored(id), message));
    }

    /** Has a speech-to-text config transcribe {@code audio}; the transcript is the result's {@code text}. */
    public LlmConfigTestResult testTranscription(LlmConfigId id, byte[] audio, String filename, String contentType) {
        if (audio == null || audio.length == 0) throw DomainException.invalid("A transcription test needs audio");
        return LlmConfigTestResult.of(runtime.get(LlmConfigTestService.class).testTranscription(stored(id), audio,
                filename == null || filename.isBlank() ? "recording.webm" : filename, contentType));
    }

    /** Has a text-to-speech config speak {@code text}. */
    public LlmSpeechTestResult testSpeech(LlmConfigId id, String text) {
        if (text == null || text.isBlank()) throw DomainException.invalid("A speech test needs a message");
        LlmConfigTestService.SpeechTest test = runtime.get(LlmConfigTestService.class).testSpeech(stored(id), text);
        return new LlmSpeechTestResult(LlmConfigTestResult.of(test.result()), test.audio(), test.contentType());
    }

    /** Saves the config, refusing a name another config has, and answers it as now stored. */
    private LlmConfig save(LlmConfig config) {
        if (config.name() == null || config.name().isBlank()) throw DomainException.invalid("An LLM config needs a name");
        llmConfigService.findConfig(config.name()).filter(other -> !other.id().equals(config.id())).ifPresent(other -> {
            throw new ConflictException(ApiError.Code.NAME_TAKEN, "Another LLM config is named '" + config.name() + "'");
        });
        LlmConfig saved = changing(() -> llmConfigService.save(config));
        return llmConfigService.findConfig(saved.id()).orElse(saved).withMaskedApiKey();
    }

    private LlmConfig stored(LlmConfigId id) {
        return llmConfigService.findConfig(id).orElseThrow(() -> notFound(id));
    }

    private static NotFoundException notFound(LlmConfigId id) {
        return new NotFoundException("There is no LLM config " + id.value());
    }

    private static <T> T changing(Supplier<T> change) {
        try {
            return change.get();
        } catch (UnsupportedOperationException readOnly) {
            throw new ConflictException(ApiError.Code.READ_ONLY, readOnly.getMessage());
        }
    }
}

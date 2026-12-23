package ai.mindconnect.agent.api.rest.controller;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.api.service.llm.LlmConfigTestResult;
import ai.mindconnect.agent.api.service.llm.LlmSpeechTestResult;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;

/**
 * External REST API for LLM configs, created and patched like agents and skills. Saving goes through the same
 * {@link LlmConfigService} as a UI save, so an {@code apiKey} is stored the same
 * way. A key never comes back: a config is answered with
 * {@link LlmConfig#MASKED_API_KEY} where it has one, and saved with it keeps the
 * key it had — at the base URL it was saved with; with a new one the masked key
 * answers 400. A config the application's configuration states is listed and read
 * like a stored one; saving or deleting it answers 409 Conflict.
 */
@Tag(name = "LLM Configs", description = "Provider configurations (model, base URL, API "
        + "key, limits) that agents and embeddings reference by name.")
@RestController
@RequestMapping("/api/llm-configs")
public class LlmConfigApiController {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigApiController.class);

    private static final String REFUSALS = " Refused with 400 (invalid) for a value of the wrong type or a config "
            + "without a name, 404 (not_found) for a config the caller cannot see, 409 for a name another config has "
            + "(name_taken), a `version` that is no longer the stored one (stale_version, with expectedVersion and "
            + "storedVersion) or a config of the application's configuration (read_only); the body is {error, code}.";

    public record TestRequest(String message) {}

    private final LlmConfigApiService llmConfigApiService;

    public LlmConfigApiController(ManagementRuntime runtime, @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper json) {
        this.llmConfigApiService = new LlmConfigApiService(new ReadCheckedLlmConfigService(
                runtime.get(LlmConfigService.class), () -> runtime.find(AccessGuard.class)), runtime,
                WireJson.of(json));
    }

    @Operation(summary = "List providers and their additional parameters",
            description = "Every supported provider plus the catalog of keys its chat model reads "
                    + "from a config's generic additionalParams map (label, kind, allowed "
                    + "values, config type they apply to).")
    @GetMapping("/providers")
    public ApiList<LlmConfigApiService.ProviderInfo> getProviders() {
        return ApiList.of(llmConfigApiService.getProviders());
    }

    @Operation(summary = "List LLM configs")
    @GetMapping
    public ApiList<LlmConfig> getConfigs() {
        log.info("GET /api/llm-configs");
        return ApiList.of(llmConfigApiService.getConfigs());
    }

    @Operation(summary = "Get an LLM config")
    @GetMapping("/{id}")
    public LlmConfig getConfig(@PathVariable String id) {
        log.info("GET /api/llm-configs/{}", id);
        return llmConfigApiService.getConfig(LlmConfigId.of(id));
    }

    @Operation(summary = "Create an LLM config",
            description = "The config in the shape GET returns; `name` is needed. `id` and `version` are the "
                    + "store's and ignored. A plaintext apiKey is encrypted (enc: prefix) by the repository before "
                    + "it hits disk — same as a UI save; enc:/plain:-tagged and ${VAR} values are stored as-is. An "
                    + "LM Studio config without a key gets the placeholder key its local server expects. Answers "
                    + "the config as stored, with its id and version." + REFUSALS)
    @PostMapping
    public LlmConfig create(@RequestBody JsonNode body) {
        LlmConfig created = llmConfigApiService.create(body);
        log.info("POST /api/llm-configs name={} → {}", created.name(), created.id().value());
        return created;
    }

    @Operation(summary = "Change an LLM config",
            description = "A JSON Merge Patch (RFC 7386) in the shape GET returns, laid over the stored config: a "
                    + "field it names is set, null removes or clears it, the others stay; a key left out or sent "
                    + "back masked (***) keeps the stored key, which goes only to the base URL it was stored with. "
                    + "`version` is the version the change was made from: the change is refused when the config was "
                    + "saved since; without it the change is made to the config as stored. A renamed config takes "
                    + "its prices along." + REFUSALS)
    @PatchMapping("/{id}")
    public LlmConfig update(@PathVariable String id, @RequestBody JsonNode patch) {
        log.info("PATCH /api/llm-configs/{}", id);
        return llmConfigApiService.update(LlmConfigId.of(id), patch);
    }

    @Operation(summary = "Delete an LLM config", description = "Its prices go with it." + REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        log.info("DELETE /api/llm-configs/{}", id);
        llmConfigApiService.delete(LlmConfigId.of(id));
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Test an LLM config",
            description = "Sends the message as a one-shot user turn through the config "
                    + "(aliases followed) and returns the reply with token counts — the "
                    + "same check as the admin UI's Test button.")
    @PostMapping("/{id}/test")
    public LlmConfigTestResult test(@PathVariable String id, @RequestBody TestRequest request) {
        log.info("POST /api/llm-configs/{}/test", id);
        return llmConfigApiService.test(LlmConfigId.of(id), request.message());
    }

    @Operation(summary = "Test a speech-to-text config",
            description = "The request body is the recording itself, its Content-Type the audio's; `filename` "
                    + "names it for the provider. Answers the test result with the transcript as `text`.")
    @PostMapping("/{id}/test-transcription")
    public LlmConfigTestResult testTranscription(@PathVariable String id,
                                                 @RequestParam(required = false) String filename,
                                                 @RequestHeader(HttpHeaders.CONTENT_TYPE) String contentType,
                                                 @RequestBody byte[] audio) {
        return llmConfigApiService.testTranscription(LlmConfigId.of(id), audio, filename, contentType);
    }

    @Operation(summary = "Test a text-to-speech config",
            description = "Speaks the message. Answers the audio, with its Content-Type; a config that failed "
                    + "answers 422 with the test result {ok: false, error, durationMillis} instead.")
    @PostMapping("/{id}/test-speech")
    public ResponseEntity<?> testSpeech(@PathVariable String id, @RequestBody TestRequest request) {
        LlmSpeechTestResult speech = llmConfigApiService.testSpeech(LlmConfigId.of(id), request.message());
        if (!speech.result().ok()) {
            return ResponseEntity.unprocessableEntity().contentType(MediaType.APPLICATION_JSON).body(speech.result());
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(speech.contentType())).body(speech.audio());
    }
}

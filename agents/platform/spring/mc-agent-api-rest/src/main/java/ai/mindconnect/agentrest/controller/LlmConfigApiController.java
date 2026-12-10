package ai.mindconnect.agentrest.controller;

import ai.mindconnect.agentrest.dto.ConflictJson;
import ai.mindconnect.agentrest.service.ConflictException;
import ai.mindconnect.agentrest.service.LlmConfigTestService;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * External REST API for LLM configs. Saving goes through the same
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

    public record TestRequest(String message) {}

    private final LlmConfigTestService testService;
    private final LlmConfigService llmConfigService;

    public LlmConfigApiController(LlmConfigTestService testService, LlmConfigService llmConfigService) {
        this.testService = testService;
        this.llmConfigService = llmConfigService;
    }

    /** One provider with the additional-parameter fields its chat model understands. */
    public record ProviderInfo(String name,
                               List<ai.mindconnect.llm.management.domain.AdditionalParamSpec> additionalParams) {}

    @Operation(summary = "List providers and their additional parameters",
            description = "Every supported provider plus the catalog of keys its chat model reads "
                    + "from a config's generic additionalParams map (label, kind, allowed "
                    + "values, config type they apply to).")
    @GetMapping("/providers")
    public List<ProviderInfo> providers() {
        return java.util.Arrays.stream(ai.mindconnect.llm.management.domain.StandardLlmModelProvider.values())
                .map(p -> new ProviderInfo(p.name(), p.additionalParams()))
                .toList();
    }

    @Operation(summary = "List LLM configs")
    @GetMapping
    public List<LlmConfig> findAll() {
        log.info("GET /api/llm-configs");
        return llmConfigService.getConfigs().stream().map(LlmConfig::withMaskedApiKey).toList();
    }

    @Operation(summary = "Get an LLM config")
    @GetMapping("/{id}")
    public ResponseEntity<LlmConfig> findById(@PathVariable String id) {
        log.info("GET /api/llm-configs/{}", id);
        return llmConfigService.findConfig(LlmConfigId.of(id))
                .map(config -> ResponseEntity.ok(config.withMaskedApiKey()))
                .orElse(ResponseEntity.notFound().build());
    }

    @Operation(summary = "Create or replace an LLM config",
            description = "Saves the config under its id. A plaintext apiKey is encrypted "
                    + "(enc: prefix) by the repository before it hits disk — same as a UI "
                    + "save; enc:/plain:-tagged and ${VAR} values are stored as-is, and the masked key "
                    + "*** keeps the stored key. A renamed "
                    + "config takes its prices along, and an LM Studio config without a key "
                    + "gets the placeholder key its local server expects.")
    @PostMapping
    public ResponseEntity<Void> save(@RequestBody LlmConfig config) {
        log.info("POST /api/llm-configs name={} provider={}", config.name(), config.provider());
        changing(() -> llmConfigService.save(config));
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "Delete an LLM config", description = "Its prices go with it.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        log.info("DELETE /api/llm-configs/{}", id);
        return changing(() -> llmConfigService.delete(LlmConfigId.of(id)))
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @Operation(summary = "Test an LLM config",
            description = "Sends the message as a one-shot user turn through the config "
                    + "(aliases followed) and returns the reply with token counts — the "
                    + "same check as the admin UI's Test button.")
    @PostMapping("/{id}/test")
    public ResponseEntity<LlmConfigTestService.Result> test(@PathVariable String id,
                                                            @RequestBody TestRequest request) {
        log.info("POST /api/llm-configs/{}/test", id);
        if (request.message() == null || request.message().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return llmConfigService.findConfig(LlmConfigId.of(id))
                .map(config -> ResponseEntity.ok(testService.test(config, request.message())))
                .orElse(ResponseEntity.notFound().build());
    }

    /** A config the service refuses, such as the masked key with a new base URL: the client fixes the request. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "bad request" : e.getMessage()));
    }

    /** A config of the application's configuration is changed where it is written, not here. */
    private static <T> T changing(Supplier<T> change) {
        try {
            return change.get();
        } catch (UnsupportedOperationException readOnly) {
            throw new ConflictException(ConflictJson.Code.READ_ONLY, readOnly.getMessage());
        }
    }
}

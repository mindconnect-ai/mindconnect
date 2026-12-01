package ai.mindconnect.agentrest.controller;

import ai.mindconnect.agentrest.service.LlmConfigTestService;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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

/**
 * External REST API for LLM configs. Persistence goes through the
 * {@link LlmConfigRepository} the host wires — an encrypting decorator in
 * both server apps, so a plaintext {@code apiKey} in the payload is stored
 * {@code enc:}-tagged, same as a UI save. Test calls share
 * {@link LlmConfigTestService} with the admin UI's Test dialog. A config the
 * application's configuration states is listed and read like a stored one; saving
 * or deleting it answers 409 Conflict.
 */
@Tag(name = "LLM Configs", description = "Provider configurations (model, base URL, API "
        + "key, limits) that agents and embeddings reference by name.")
@RestController
@RequestMapping("/api/llm-configs")
public class LlmConfigApiController {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigApiController.class);

    public record TestRequest(String message) {}

    private final LlmConfigRepository repository;
    private final LlmConfigTestService testService;
    private final LlmConfigService llmConfigService;

    public LlmConfigApiController(LlmConfigRepository repository, LlmConfigTestService testService,
                                  LlmConfigService llmConfigService) {
        this.repository = repository;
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
        return repository.findAll();
    }

    @Operation(summary = "Get an LLM config")
    @GetMapping("/{id}")
    public ResponseEntity<LlmConfig> findById(@PathVariable String id) {
        log.info("GET /api/llm-configs/{}", id);
        return repository.findById(LlmConfigId.of(id))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @Operation(summary = "Create or replace an LLM config",
            description = "Saves the config under its id. A plaintext apiKey is encrypted "
                    + "(enc: prefix) by the repository before it hits disk — same as a UI "
                    + "save; enc:/plain:-tagged and ${VAR} values are stored as-is. A renamed "
                    + "config takes its prices along, and an LM Studio config without a key "
                    + "gets the placeholder key its local server expects.")
    @PostMapping
    public ResponseEntity<Void> save(@RequestBody LlmConfig config) {
        log.info("POST /api/llm-configs name={} provider={}", config.name(), config.provider());
        llmConfigService.save(config);
        return ResponseEntity.ok().build();
    }

    /** A config of the application's configuration is changed where it is written, not here. */
    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Map<String, String>> readOnly(UnsupportedOperationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    @Operation(summary = "Delete an LLM config", description = "Its prices go with it.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        log.info("DELETE /api/llm-configs/{}", id);
        return llmConfigService.delete(LlmConfigId.of(id))
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /**
     * Sends {@code message} as a one-shot user turn through the config
     * (aliases followed) and returns the reply with token counts — the same
     * check as the admin UI's Test button.
     */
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
        return repository.findById(LlmConfigId.of(id))
                .map(config -> ResponseEntity.ok(testService.test(config, request.message())))
                .orElse(ResponseEntity.notFound().build());
    }
}

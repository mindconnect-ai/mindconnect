package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.llm.gateway.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Managing the configs of a namespace, by name. A key is never shown: a config comes back with
 * {@link LlmConfig#MASKED_API_KEY} where it has one, and saved with it keeps the key it had.
 */
@RestController
@RequestMapping("/api/ns/{namespace}/configs")
@Tag(name = "Configs", description = "Manage the LLM configs of a namespace")
class LlmConfigController {

    private final LlmConfigService service;

    LlmConfigController(LlmConfigService service) {
        this.service = service;
    }

    @Operation(summary = "Every config of the namespace")
    @GetMapping
    List<LlmConfig> list(@PathVariable String namespace) {
        return service.getConfigs().stream().map(LlmConfig::withMaskedApiKey).toList();
    }

    @Operation(summary = "One config by name")
    @GetMapping("/{name}")
    LlmConfig get(@PathVariable String namespace, @PathVariable String name) {
        return stored(name).withMaskedApiKey();
    }

    /**
     * Creates or replaces a config. Without an id it replaces the config of the
     * same name, or is a new one; with a version it saves only if that is still
     * the stored one.
     */
    @Operation(summary = "Create or replace a config")
    @PostMapping
    LlmConfig save(@PathVariable String namespace, @RequestBody LlmConfig config) {
        return service.save(config.id() != null ? config : withId(config,
                service.findConfig(config.name()).map(LlmConfig::id).orElseGet(LlmConfigId::random))).withMaskedApiKey();
    }

    @Operation(summary = "Delete a config and its prices")
    @DeleteMapping("/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String namespace, @PathVariable String name) {
        service.delete(stored(name).id());
    }

    private LlmConfig stored(String name) {
        return service.findConfig(name).orElseThrow(() -> new UnknownLlmConfigException(name));
    }

    private static LlmConfig withId(LlmConfig c, LlmConfigId id) {
        return new LlmConfig(id, c.name(), c.provider(), c.model(), c.baseUrl(), c.apiKey(),
                c.defaultTemperature(), c.maxOutputTokens(), c.additionalParams(), c.contextWindowTokens(),
                c.isAlias(), c.delegatesTo(), c.retry(), c.rateLimit(), c.type(), c.capabilities(),
                c.fallbackModels(), c.version());
    }
}

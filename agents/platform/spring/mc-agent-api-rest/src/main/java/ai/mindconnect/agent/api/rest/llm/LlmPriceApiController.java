package ai.mindconnect.agent.api.rest.llm;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.llm.LlmPriceApiService;
import ai.mindconnect.agent.api.service.llm.LlmPriceView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the prices of an LLM config: what {@link LlmPriceApiService} does, as JSON. */
@Tag(name = "LLM prices", description = "What the models of an LLM config cost, by period.")
@RestController
@RequestMapping("/api/llm-configs/{configId}/prices")
public class LlmPriceApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) for a price without a model, a start day or "
            + "rates, or whose period overlaps another of the same model, 403 (forbidden) when the caller may not "
            + "change prices and 404 (not_found) for a config the caller cannot see or a price it has not; the "
            + "body is {error, code}.";

    private final LlmPriceApiService llmPriceApiService;

    public LlmPriceApiController(ManagementRuntime runtime) {
        this.llmPriceApiService = new LlmPriceApiService(new ReadCheckedLlmConfigService(
                runtime.get(LlmConfigService.class), () -> runtime.find(AccessGuard.class)),
                runtime.get(LlmPriceService.class));
    }

    @Operation(summary = "List the prices of an LLM config",
            description = "Each {id, model, validFrom, validTo, currency, inputPerMillion, outputPerMillion, "
                    + "cachedInputPerMillion}: per million tokens, valid from `validFrom` up to but not "
                    + "including `validTo`.")
    @GetMapping
    public ApiList<LlmPriceView> getPrices(@PathVariable String configId) {
        return ApiList.of(llmPriceApiService.getPrices(LlmConfigId.of(configId)));
    }

    @Operation(summary = "Get a price")
    @GetMapping("/{priceId}")
    public LlmPriceView getPrice(@PathVariable String configId, @PathVariable String priceId) {
        return llmPriceApiService.getPrice(LlmConfigId.of(configId), priceId);
    }

    @Operation(summary = "Add a price",
            description = "Body {model, validFrom, validTo?, currency?, inputPerMillion, outputPerMillion, "
                    + "cachedInputPerMillion?}; `currency` is USD when left out." + REFUSALS)
    @PostMapping
    public LlmPriceView create(@PathVariable String configId, @RequestBody LlmPriceView price) {
        return llmPriceApiService.create(LlmConfigId.of(configId), price);
    }

    @Operation(summary = "Replace a price", description = "The body of a new price." + REFUSALS)
    @PutMapping("/{priceId}")
    public LlmPriceView update(@PathVariable String configId, @PathVariable String priceId,
                               @RequestBody LlmPriceView price) {
        return llmPriceApiService.update(LlmConfigId.of(configId), priceId, price);
    }

    @Operation(summary = "Remove a price", description = REFUSALS)
    @DeleteMapping("/{priceId}")
    public ResponseEntity<Void> delete(@PathVariable String configId, @PathVariable String priceId) {
        llmPriceApiService.delete(LlmConfigId.of(configId), priceId);
        return ResponseEntity.noContent().build();
    }
}

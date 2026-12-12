package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.service.LlmPriceUiService;
import ai.mindconnect.ui.model.UiNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Pricing section of an LLM config on its own, a bare node: the endpoint framework answers a page or a
 * patch, so this one stays a controller. The rest of the prices is {@link LlmPriceUiService}.
 */
@RestController
@RequestMapping(LlmConfigUiService.API)
public class LlmPriceUiController {

    private final LlmPriceUiService pricing;

    public LlmPriceUiController(LlmPriceUiService pricing) {
        this.pricing = pricing;
    }

    @GetMapping("/{id}/prices")
    public UiNode section(@PathVariable("id") String configId) {
        return pricing.section(configId);
    }
}

package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmPriceUiService;
import ai.mindconnect.ui.model.UiNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin UI LLM configs: the Pricing section as a bare node, a controller because the endpoint
 * framework answers only pages or patches.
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

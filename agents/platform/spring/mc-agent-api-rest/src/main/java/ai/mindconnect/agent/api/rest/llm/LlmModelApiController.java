package ai.mindconnect.agent.api.rest.llm;

import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.api.service.llm.LlmModelApiService;
import ai.mindconnect.agent.api.service.llm.LlmModelListingView;
import ai.mindconnect.agent.api.service.llm.LlmModelQuery;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import okhttp3.OkHttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the models a provider serves: what {@link LlmModelApiService} does, as JSON. */
@Tag(name = "LLM models", description = "The models a provider serves, to choose a config's model from.")
@RestController
@RequestMapping("/api/llm-configs")
public class LlmModelApiController {

    private static final String ANSWER = " Answers {baseUrl, available, error, models}, each model {id, label, "
            + "type?, contextWindowTokens?, loaded?}; a provider that could not be asked is `available` false "
            + "with the `error`, not a refusal.";

    private final LlmModelApiService llmModelApiService;

    public LlmModelApiController(ManagementRuntime runtime, ObjectProvider<OkHttpClient> httpClient,
                                 @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper json) {
        this.llmModelApiService = new LlmModelApiService(new ReadCheckedLlmConfigService(
                runtime.get(LlmConfigService.class), () -> runtime.find(AccessGuard.class)), runtime,
                httpClient.getIfAvailable(OkHttpClient::new), WireJson.of(json));
    }

    @Operation(summary = "List the models of a stored config's provider",
            description = "Asked with the stored key, which is not answered." + ANSWER)
    @GetMapping("/{id}/models")
    public LlmModelListingView getModels(@PathVariable String id) {
        return llmModelApiService.getModels(LlmConfigId.of(id));
    }

    @Operation(summary = "List the models of a provider before a config is saved",
            description = "Body {provider, baseUrl?, apiKey?, configId?}. `apiKey` sent as *** means the key of "
                    + "the stored config `configId`; it is only sent to that config's own base URL. A key that "
                    + "is a ${VAR} or encrypted is only resolved for a saved config." + ANSWER)
    @PostMapping("/models")
    public LlmModelListingView findModels(@RequestBody LlmModelQuery query) {
        return llmModelApiService.findModels(query);
    }
}

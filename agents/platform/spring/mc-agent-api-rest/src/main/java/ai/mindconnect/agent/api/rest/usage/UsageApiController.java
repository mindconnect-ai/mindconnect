package ai.mindconnect.agent.api.rest.usage;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.usage.UsageApiService;
import ai.mindconnect.agent.api.service.usage.SessionCost;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for usage and cost: what {@link UsageApiService} does, as JSON. */
@Tag(name = "Usage", description = "The tokens sessions used and what they cost.")
@RestController
@RequestMapping("/api")
public class UsageApiController {

    private static final String ANSWER = " Answers {usage, cost, costByModel}: `usage` the tokens in `total` and "
            + "`byModel`, `cost` the `amountByCurrency` and the `unpriced` usage no price covers, `costByModel` "
            + "one cost per entry of `usage.byModel`.";

    private final UsageApiService usageApiService;

    public UsageApiController(ManagementRuntime runtime) {
        this.usageApiService = new UsageApiService(runtime);
    }

    @Operation(summary = "Get the usage and cost of a session",
            description = "Counted with the sub-agent sessions under it." + ANSWER)
    @GetMapping("/sessions/{sessionId}/usage")
    public SessionCost getSessionUsage(@PathVariable String sessionId) {
        return usageApiService.getSessionUsage(SessionId.of(sessionId));
    }

    @Operation(summary = "Get the usage and cost of the caller's sessions of an agent", description = ANSWER)
    @GetMapping("/agents/{agentId}/usage")
    public SessionCost getAgentUsage(@PathVariable String agentId) {
        return usageApiService.getAgentUsage(AgentId.of(agentId));
    }
}

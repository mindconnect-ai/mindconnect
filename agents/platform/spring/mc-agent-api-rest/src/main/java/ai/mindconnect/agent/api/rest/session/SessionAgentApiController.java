package ai.mindconnect.agent.api.rest.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.api.service.session.SessionAgentApiService;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the agent a session runs on: what {@link SessionAgentApiService} does, as JSON. */
@Tag(name = "Sessions")
@RestController
@RequestMapping("/api/sessions/{sessionId}/agent")
public class SessionAgentApiController {

    private final SessionAgentApiService sessionAgentApiService;

    public SessionAgentApiController(ManagementRuntime runtime,
                                     @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper json) {
        this.sessionAgentApiService = new SessionAgentApiService(runtime, WireJson.of(json));
    }

    @Operation(summary = "Get the agent a session runs on",
            description = "The session's own copy of a definition, in the shape of an agent's `definition`: the "
                    + "next turn runs on it. 404 (not_found) for a session that is not the caller's or runs "
                    + "on no agent.")
    @GetMapping
    public AgentDefinition getAgent(@PathVariable String sessionId) {
        return sessionAgentApiService.getAgent(SessionId.of(sessionId));
    }

    @Operation(summary = "Change the agent a session runs on",
            description = "A JSON Merge Patch laid over the session's copy, as an agent's `definition` is "
                    + "patched: `modelSettings.model`, `instructions`, `tools` and `subAgents` are what a chat "
                    + "changes; an array is replaced whole. Only this session changes; the stored agent stays, "
                    + "and the session answers `agentChangedInSession` from then on. Answers the copy as it is "
                    + "now. 400 (invalid) for a field a definition does not have or a value no agent could run "
                    + "with.")
    @PatchMapping
    public AgentDefinition changeAgent(@PathVariable String sessionId, @RequestBody JsonNode patch) {
        return sessionAgentApiService.changeAgent(SessionId.of(sessionId), patch);
    }
}

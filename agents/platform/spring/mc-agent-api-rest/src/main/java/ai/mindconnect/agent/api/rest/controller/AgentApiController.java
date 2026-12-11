package ai.mindconnect.agent.api.rest.controller;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.rest.dto.UpdateToolsRequest;
import ai.mindconnect.agent.api.service.Agent;
import ai.mindconnect.agent.api.service.AgentEdit;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.api.service.AgentTool;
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

/**
 * External REST API for the agents of the caller's namespace: what {@link AgentService} does, as JSON. An agent
 * is answered as an {@link Agent}, and taken back in the same shape as an {@link AgentEdit}; a refusal is an
 * {@link ai.mindconnect.agent.api.service.ApiError} ({@link ApiErrorAdvice}).
 */
@Tag(name = "Agents")
@RestController
@RequestMapping("/api/agents")
public class AgentApiController {

    private static final String REFUSALS = " Refused with 400 (INVALID) for a value no agent could run with, 403 "
            + "(FORBIDDEN) when the caller may not manage the agent, 404 (NOT_FOUND) for an agent the caller cannot "
            + "see, 409 for a name another agent has (NAME_TAKEN) or a `version` that is no longer the stored one "
            + "(STALE_VERSION, with expectedVersion and storedVersion); the body is {error, code}.";

    private final AgentService agentService;

    public AgentApiController(AgentService agentService) {
        this.agentService = agentService;
    }

    @Operation(summary = "List agents")
    @GetMapping
    public List<Agent> getAgents() {
        return agentService.getAgents().stream().map(Agent::of).toList();
    }

    @Operation(summary = "Get an agent")
    @GetMapping("/{agentId}")
    public Agent getAgent(@PathVariable String agentId) {
        return Agent.of(agentService.getAgent(AgentId.of(agentId)));
    }

    @Operation(summary = "Create an agent",
            description = "Takes the fields of an update; `name` is needed. Without `llmConfigName` the agent "
                    + "runs on the installation's default config; where there is none, the request is refused." + REFUSALS)
    @PostMapping
    public Agent create(@RequestBody AgentEdit edit) {
        return Agent.of(agentService.create(edit));
    }

    @Operation(summary = "Update an agent",
            description = "The agent in the shape GET returns it, whole or in part: a field left out (or null) keeps "
                    + "its value, its empty value clears it (\"\", [], {}, 0 for maxToolResultChars); name, "
                    + "llmConfigName and maxIterations cannot be cleared, skills need a mode (ALL, NONE, SPECIFIC). "
                    + "`tools` replaces the whole list. A model of its own keeps the agent's other model settings. "
                    + "Send `version` as read to have the update refused when the agent was saved since; without "
                    + "it the update is made to the agent as stored." + REFUSALS)
    @PutMapping("/{agentId}")
    public Agent update(@PathVariable String agentId, @RequestBody AgentEdit edit) {
        return Agent.of(agentService.update(AgentId.of(agentId), edit));
    }

    @Operation(summary = "Replace an agent's tools",
            description = "Sets the complete tool list, as `tools` of an update does: tools not in the request are "
                    + "removed, one sent with enabled=false too. A tool without an id is given one; two tools of one "
                    + "name and a path override outside the namespace's directory are refused." + REFUSALS)
    @PutMapping("/{agentId}/tools")
    public Agent updateTools(@PathVariable String agentId, @RequestBody UpdateToolsRequest req) {
        return Agent.of(agentService.changeTools(AgentId.of(agentId), null, stored -> AgentTool.bindings(req.tools())));
    }

    @Operation(summary = "Duplicate an agent",
            description = "Creates \"{name}-copy\" with a fresh id and the same tools." + REFUSALS)
    @PostMapping("/{agentId}/copy")
    public Agent copy(@PathVariable String agentId) {
        return Agent.of(agentService.copy(AgentId.of(agentId)));
    }

    @Operation(summary = "Delete an agent", description = "Sessions on it keep its definition." + REFUSALS)
    @DeleteMapping("/{agentId}")
    public ResponseEntity<Void> delete(@PathVariable String agentId) {
        agentService.delete(AgentId.of(agentId));
        return ResponseEntity.noContent().build();
    }
}

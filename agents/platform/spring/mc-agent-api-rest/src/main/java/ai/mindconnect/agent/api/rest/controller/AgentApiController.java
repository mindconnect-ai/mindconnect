package ai.mindconnect.agent.api.rest.controller;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.jackson.MergePatch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST API for the agents of the caller's namespace: what {@link AgentService} does, as JSON. An agent
 * is the runtime's {@link ManagedAgent}, read, created and patched in that one shape; a refusal is an
 * {@link ai.mindconnect.agent.api.service.ApiError} ({@link ApiErrorAdvice}).
 */
@Tag(name = "Agents")
@RestController
@RequestMapping("/api/agents")
public class AgentApiController {

    private static final String REFUSALS = " Refused with 400 (INVALID) for a field the agent does not have, a value "
            + "of the wrong type or one no agent could run with, 403 (FORBIDDEN) when the caller may not manage the "
            + "agent, 404 (NOT_FOUND) for an agent the caller cannot see, 409 for a name another agent has "
            + "(NAME_TAKEN) or a `version` that is no longer the stored one (STALE_VERSION, with expectedVersion and "
            + "storedVersion); the body is {error, code}.";

    private final AgentService agentService;
    private final MergePatch mergePatch;

    public AgentApiController(AgentService agentService, ObjectMapper json) {
        this.agentService = agentService;
        this.mergePatch = new MergePatch(json);
    }

    @Operation(summary = "List agents")
    @GetMapping
    public List<ManagedAgent> getAgents() {
        return agentService.getAgents();
    }

    @Operation(summary = "Get an agent")
    @GetMapping("/{agentId}")
    public ManagedAgent getAgent(@PathVariable String agentId) {
        return agentService.getAgent(AgentId.of(agentId));
    }

    @Operation(summary = "Create an agent",
            description = "The agent in the shape GET returns; `definition.name`, `definition.modelSettings.model` "
                    + "and `definition.maxRounds` are needed, a list or map left out is empty, `status` is ACTIVE "
                    + "unless it says otherwise. `id`, `createdAt`, `updatedAt` and `version` are the store's and "
                    + "ignored." + REFUSALS)
    @PostMapping
    public ManagedAgent create(@RequestBody JsonNode body) {
        return agentService.create(mergePatch.read(body, ManagedAgent.class));
    }

    @Operation(summary = "Change an agent",
            description = "A JSON Merge Patch (RFC 7386) in the shape GET returns, laid over the stored agent: a "
                    + "field it names is set, null removes or clears it, the others stay, at every depth "
                    + "(`definition.metadata` key by key, `definition.modelSettings` field by field); an array "
                    + "(`definition.tools`) is replaced whole. `version` is the version the change was made from: "
                    + "the change is refused when the agent was saved since; without it the change is made to the "
                    + "agent as stored. `id`, `createdAt` and `updatedAt` are the store's and ignored." + REFUSALS)
    @PatchMapping("/{agentId}")
    public ManagedAgent update(@PathVariable String agentId, @RequestBody JsonNode patch) {
        return agentService.update(AgentId.of(agentId), MergePatch.version(patch),
                mergePatch.of(patch, ManagedAgent.class));
    }

    @Operation(summary = "Duplicate an agent",
            description = "Creates \"{name}-copy\" with a fresh id and the same tools." + REFUSALS)
    @PostMapping("/{agentId}/copy")
    public ManagedAgent copy(@PathVariable String agentId) {
        return agentService.copy(AgentId.of(agentId));
    }

    @Operation(summary = "Delete an agent", description = "Sessions on it keep its definition." + REFUSALS)
    @DeleteMapping("/{agentId}")
    public ResponseEntity<Void> delete(@PathVariable String agentId) {
        agentService.delete(AgentId.of(agentId));
        return ResponseEntity.noContent().build();
    }
}

package ai.mindconnect.agent.api.service.agent;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.MergePatch;

/**
 * The agents of the REST API, one method per endpoint: a body or a merge patch read into an agent, the version a
 * patch names, and the defaults a new agent's body leaves out; creating and changing is the runtime's
 * {@link AgentEditingService}'s.
 */
public final class AgentApiService {

    private final ManagementRuntime runtime;
    private final ObjectMapper json;
    private final MergePatch mergePatch;

    public AgentApiService(ManagementRuntime runtime, ObjectMapper json) {
        this.runtime = runtime;
        this.json = json;
        this.mergePatch = new MergePatch(json);
    }

    public List<ManagedAgent> getAgents() {
        return editing().getAgents();
    }

    public ManagedAgent getAgent(AgentId id) {
        return editing().getAgent(id);
    }

    public ManagedAgent create(JsonNode body) {
        return editing().create(mergePatch.read(MergePatch.merged(draft(body), body), ManagedAgent.class));
    }

    public ManagedAgent update(AgentId id, JsonNode patch) {
        Long version = MergePatch.version(patch);
        return version == null ? editing().update(id, mergePatch.of(patch, ManagedAgent.class))
                : editing().update(id, version, mergePatch.of(patch, ManagedAgent.class));
    }

    public ManagedAgent copy(AgentId id) {
        return editing().copy(id);
    }

    public void delete(AgentId id) {
        editing().delete(id);
    }

    private JsonNode draft(JsonNode body) {
        ObjectNode draft = JsonNodeFactory.instance.objectNode();
        draft.set("status", json.valueToTree(ManagedAgent.Status.ACTIVE));
        ObjectNode definition = draft.putObject("definition").put("maxRounds", AgentDefinition.DEFAULT_MAX_ROUNDS);
        if (!body.path("definition").path("modelSettings").path("model").isTextual()) {
            definition.putObject("modelSettings").put("model", editing().findDefaultModel().orElseThrow(() ->
                    DomainException.invalid("definition.modelSettings.model is needed: this installation has no "
                            + "default model")));
        }
        return draft;
    }

    private AgentEditingService editing() {
        return runtime.get(AgentEditingService.class);
    }
}

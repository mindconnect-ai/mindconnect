package ai.mindconnect.agent.api.service.agent;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.MergePatch;

/**
 * The agents of the REST API, one method per endpoint: a body or a merge patch read into an agent, the version a
 * patch names, and the defaults a new agent's body leaves out; creating and changing is {@link AgentEditingService}'s.
 */
public final class AgentApiService {

    private final AgentEditingService editing;
    /** Reads a body or a merge patch into an agent, refusing a field it does not have as INVALID. */
    private final MergePatch mergePatch;

    /** @param json how an agent is read from JSON */
    public AgentApiService(AgentEditingService editing, ObjectMapper json) {
        this.editing = editing;
        this.mergePatch = new MergePatch(json);
    }

    public List<ManagedAgent> getAgents() {
        return editing.getAgents();
    }

    public ManagedAgent getAgent(AgentId id) {
        return editing.getAgent(id);
    }

    /**
     * A new agent as {@code body} describes it, over the defaults of a new one.
     *
     * @throws DomainException INVALID where the body names no model and the installation has no default, or names a
     *                         field an agent does not have
     */
    public ManagedAgent create(JsonNode body) {
        return editing.create(mergePatch.read(MergePatch.merged(draft(body), body), ManagedAgent.class));
    }

    /** The stored agent with {@code patch} merged over it, as of the version the patch names, if any. */
    public ManagedAgent update(AgentId id, JsonNode patch) {
        return editing.update(id, Optional.ofNullable(MergePatch.version(patch)),
                mergePatch.of(patch, ManagedAgent.class));
    }

    public ManagedAgent copy(AgentId id) {
        return editing.copy(id);
    }

    public void delete(AgentId id) {
        editing.delete(id);
    }

    /**
     * What a new agent is before {@code body} says anything of it, in the shape the agent is read in: active,
     * with the default number of rounds, and on the default model where the body names none.
     *
     * @throws DomainException INVALID where the body names no model and the installation has no default
     */
    private JsonNode draft(JsonNode body) {
        ObjectNode draft = JsonNodeFactory.instance.objectNode().put("status", ManagedAgent.Status.ACTIVE.name());
        ObjectNode definition = draft.putObject("definition").put("maxRounds", AgentDefinition.DEFAULT_MAX_ROUNDS);
        if (!body.path("definition").path("modelSettings").path("model").isTextual()) {
            definition.putObject("modelSettings").put("model", editing.defaultModel().orElseThrow(() ->
                    DomainException.invalid("definition.modelSettings.model is needed: this installation has no "
                            + "default model")));
        }
        return draft;
    }
}

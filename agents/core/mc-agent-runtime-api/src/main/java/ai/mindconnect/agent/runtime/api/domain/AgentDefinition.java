package ai.mindconnect.agent.runtime.api.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What an agent is: its instructions, the model it prefers, the tools it may
 * use. A value — where it is kept and how it is found is an
 * {@code AgentResolver}'s business.
 *
 * @param name          what the agent is called and found by. A name, not an
 *                      id: an agent in a project directory replaces the one
 *                      of the same name in the home directory, which only a
 *                      name can say
 * @param description   when to use the agent — what a calling agent's model
 *                      reads to decide whether to hand it a task
 * @param modelSettings the agent's layer of the model settings; a request or
 *                      a session may override any of it
 * @param tools         the tools the agent may use, resolved by name through
 *                      a {@code SessionToolResolver}; each says whether it is
 *                      offered at once or only after a search
 * @param maxRounds     the model rounds one turn may take
 * @param metadata      whatever else belongs to the agent and is not the
 *                      runtime's business: a capability's settings for it —
 *                      the sub-agents it may hand a task to, say — or what a
 *                      user interface shows. The runtime carries it and
 *                      never reads it; whoever puts something here names
 *                      the key after itself, and keeps to values that
 *                      survive being stored — strings, numbers, booleans,
 *                      lists and maps
 */
public record AgentDefinition(
        String name,
        String description,
        String instructions,
        ModelSettings modelSettings,
        List<ToolBinding> tools,
        int maxRounds,
        Map<String, Object> metadata
) {

    public AgentDefinition {
        tools = List.copyOf(tools);
        metadata = Map.copyOf(metadata);
    }

    /** This agent with other model settings: how a turn keeps the settings it runs with. */
    public AgentDefinition withModelSettings(ModelSettings settings) {
        return new AgentDefinition(name, description, instructions, settings, tools, maxRounds, metadata);
    }

    /**
     * This definition with another value under {@code key} of its metadata;
     * {@code null} takes the entry away. How a capability's setting is
     * changed without knowing the rest of the definition.
     */
    public AgentDefinition with(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        if (value == null) {
            changed.remove(key);
        } else {
            changed.put(key, value);
        }
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, changed);
    }

    /** Whether the agent may use the tool at all, offered at once or not. */
    public boolean uses(String toolName) {
        return binding(toolName).isPresent();
    }

    /** How this agent uses the tool; empty when it does not name it. */
    public Optional<ToolBinding> binding(String toolName) {
        return tools.stream().filter(tool -> tool.name().equals(toolName)).findFirst();
    }
}

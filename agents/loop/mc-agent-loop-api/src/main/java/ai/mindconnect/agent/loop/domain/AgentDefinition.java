package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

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

    /**
     * The key in {@link #metadata} under which an agent names the agents it may
     * hand a task to: a list of agent names. Here, in one place, because a bare
     * loop and a session both read it, and stored agents carry it.
     */
    public static final String SUB_AGENT = "subAgents";

    /**
     * The key in {@link #metadata} that picks an agent's skills: a list of skill
     * names. Without the key the agent may load every skill there is — one added
     * later is in reach without touching the agent; with an empty list it has
     * none.
     */
    public static final String SKILL = "skills";

    /**
     * The key in {@link #metadata} under which a stored agent carries its id, for
     * the tools that keep something per agent. Here and not with management,
     * which stores agents, because the runtime reads it and knows no management.
     */
    public static final String AGENT_ID = "id";

    /** The model rounds one turn may take where nobody says otherwise. */
    public static final int DEFAULT_MAX_ROUNDS = 20;

    public AgentDefinition {
        tools = List.copyOf(tools);
        metadata = Map.copyOf(metadata);
    }

    /**
     * An agent with a name, what it is for and its instructions — no model of its
     * own, no tools, every skill in reach, nobody to hand a task to — to be
     * filled in with the {@code with…} methods.
     */
    public static AgentDefinition of(String name, String description, String instructions) {
        return new AgentDefinition(name, description, instructions, ModelSettings.NONE, List.of(), DEFAULT_MAX_ROUNDS,
                Map.of());
    }

    /** This agent on another model, the rest of its model settings kept. */
    public AgentDefinition withModel(String model) {
        return withModelSettings(new ModelSettings(model, modelSettings.temperature(), modelSettings.maxOutputTokens(),
                modelSettings.reasoningEffort(), modelSettings.extra()));
    }

    /** This agent with these tools too, each offered at once. */
    public AgentDefinition withTool(String... toolName) {
        List<ToolBinding> more = new ArrayList<>(tools);
        Stream.of(toolName).filter(name -> !uses(name)).map(ToolBinding::of).forEach(more::add);
        return new AgentDefinition(name, description, instructions, modelSettings, more, maxRounds, metadata);
    }

    /** This agent with these skills in reach too; the first one picked ends "every skill". */
    public AgentDefinition withSkill(String... skillName) {
        return with(SKILL, joined(skills().orElse(List.of()), skillName));
    }

    /** This agent able to hand a task to these agents too. */
    public AgentDefinition withSubAgent(String... agentName) {
        return with(SUB_AGENT, joined(subAgents(), agentName));
    }

    /** The agents this one may hand a task to; none when it names none. */
    public List<String> subAgents() {
        return metadata.get(SUB_AGENT) instanceof List<?> names ? names.stream().map(String::valueOf).toList() : List.of();
    }

    /** The skills this agent may load; empty when it may load every skill, an empty list when none. */
    public Optional<List<String>> skills() {
        return metadata.get(SKILL) instanceof List<?> picked
                ? Optional.of(picked.stream().map(String::valueOf).toList()) : Optional.empty();
    }

    private static List<String> joined(List<String> before, String... more) {
        List<String> all = new ArrayList<>(before);
        Stream.of(more).filter(name -> !all.contains(name)).forEach(all::add);
        return List.copyOf(all);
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

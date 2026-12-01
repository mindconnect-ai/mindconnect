package ai.mindconnect.agent.loop.domain;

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
 *                      runtime's business: a capability's settings for it
 *                      or what a user interface shows. The runtime carries
 *                      it and never reads it; whoever puts something here
 *                      names the key after itself, and keeps to values that
 *                      survive being stored — strings, numbers, booleans,
 *                      lists and maps. The agent's {@linkplain #subAgents()
 *                      sub-agents} and {@linkplain #skills() skills} are
 *                      kept here too, under keys of their own, so a stored
 *                      agent keeps the shape it has always had; they are
 *                      read and set with their own methods, never by key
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

    /** The key in {@link #metadata} under which stored agents carry their sub-agents: a list of agent names. */
    private static final String SUB_AGENT = "subAgents";

    /** The key in {@link #metadata} under which stored agents carry their skills: a list of skill names. */
    private static final String SKILL = "skills";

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

    /**
     * This agent with exactly these tools, by name, each offered at once, in place of the ones it
     * named before; an empty list is none.
     */
    public AgentDefinition withTools(List<String> toolNames) {
        return new AgentDefinition(name, description, instructions, modelSettings,
                toolNames.stream().distinct().map(ToolBinding::of).toList(), maxRounds, metadata);
    }

    /** {@link #withTools(List)} with the names given one by one. */
    public AgentDefinition withTools(String... toolNames) {
        return withTools(List.of(toolNames));
    }

    /**
     * This agent able to hand a task to exactly these agents, by name, in place of the ones it
     * named before; an empty list is nobody.
     */
    public AgentDefinition withSubAgents(List<String> agentNames) {
        return withMetadata(SUB_AGENT, List.copyOf(agentNames));
    }

    /** {@link #withSubAgents(List)} with the names given one by one. */
    public AgentDefinition withSubAgents(String... agentNames) {
        return withSubAgents(List.of(agentNames));
    }

    /**
     * This agent with exactly these skills in reach, by name, in place of the ones it had before;
     * an empty list is none. {@link #withEverySkill} undoes the choice.
     */
    public AgentDefinition withSkills(List<String> skillNames) {
        return withMetadata(SKILL, List.copyOf(skillNames));
    }

    /** {@link #withSkills(List)} with the names given one by one. */
    public AgentDefinition withSkills(String... skillNames) {
        return withSkills(List.of(skillNames));
    }

    /** This agent with every skill in reach, also one added later, as an agent that never picked any. */
    public AgentDefinition withEverySkill() {
        return withMetadata(SKILL, null);
    }

    /** The agents this one may hand a task to; none when it names none. */
    public List<String> subAgents() {
        return metadata.get(SUB_AGENT) instanceof List<?> names ? names.stream().map(String::valueOf).toList() : List.of();
    }

    /**
     * The skills this agent may load: empty when it may load every skill there is — one added later
     * is in reach without touching the agent — and an empty list when none. Optional where
     * {@link #subAgents()} is a plain list because "absent" means "every skill" here, while an agent
     * that names no sub-agent has none.
     */
    public Optional<List<String>> skills() {
        return metadata.get(SKILL) instanceof List<?> picked
                ? Optional.of(picked.stream().map(String::valueOf).toList()) : Optional.empty();
    }

    /** This agent with other model settings: how a turn keeps the settings it runs with. */
    public AgentDefinition withModelSettings(ModelSettings settings) {
        return new AgentDefinition(name, description, instructions, settings, tools, maxRounds, metadata);
    }

    /** This agent with other instructions, the rest kept. */
    public AgentDefinition withInstructions(String instructions) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata);
    }

    /** This agent with another description of when to use it, the rest kept. */
    public AgentDefinition withDescription(String description) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata);
    }

    /** This agent allowed another number of model rounds per turn, the rest kept. */
    public AgentDefinition withMaxRounds(int maxRounds) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata);
    }

    /**
     * This agent with exactly these bindings in place of the ones it had before: the way to name a
     * tool that asks first, is offered only after a search or carries a description of its own
     * ({@code ToolBinding.of("deploy").withNeedsApproval(true)}, {@code ToolBinding.deferred("search")}),
     * or one tool under another name with parameters fixed in advance
     * ({@code ToolBinding.of("search_contracts").forTool("search_archive").withFixedParameter("collection", "contracts")}).
     * {@link #withTools} is the short form for tools offered at once; it replaces the bindings as this
     * does, so a plain tool beside a configured one is named here too, as {@code ToolBinding.of("glob")}.
     */
    public AgentDefinition withToolBindings(List<ToolBinding> bindings) {
        return new AgentDefinition(name, description, instructions, modelSettings, bindings, maxRounds, metadata);
    }

    /** {@link #withToolBindings(List)} with the bindings given one by one. */
    public AgentDefinition withToolBindings(ToolBinding... bindings) {
        return withToolBindings(List.of(bindings));
    }

    /**
     * This definition with another value under {@code key} of its metadata;
     * {@code null} takes the entry away. How a capability's setting is
     * changed without knowing the rest of the definition.
     */
    public AgentDefinition withMetadata(String key, Object value) {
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

package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What an agent is: its instructions, the model it runs on, the tools it may
 * use. Written with {@link #of} and the {@code with…} methods. A value — where
 * it is kept and how it is found is an {@code AgentResolver}'s business.
 *
 * @param name          what the agent is called and found by. A name, not an
 *                      id: an agent in a project directory replaces the one
 *                      of the same name in the home directory, which only a
 *                      name can say
 * @param description   when to use the agent — what a calling agent's model
 *                      reads to decide whether to hand it a task
 * @param modelSettings the agent's layer of the model settings, which names
 *                      the model at least; a request or a session may
 *                      override any of it
 * @param tools         the tools the agent may use, resolved by name where the
 *                      agent runs; each says whether it is offered at once or
 *                      only after a search
 * @param maxRounds     the model rounds one turn may take
 * @param metadata      what belongs to the agent and not to the runtime, under
 *                      keys named after their owner, in storable values
 *                      (strings, numbers, booleans, lists and maps); the
 *                      {@linkplain #subAgents() sub-agents} and
 *                      {@linkplain #skills() skills} are kept here too and
 *                      read with their own methods, never by key
 * @param source        where the agent came from, set by whoever supplies it
 *                      and never by its caller; {@code null} reads as
 *                      {@link AgentSource#INLINE}
 * @param file          the file a {@link AgentSource#USER user's} or
 *                      {@link AgentSource#PROJECT project's} agent was read
 *                      from, as its owner knows it — {@code ~/…} for the
 *                      user's, relative to the working directory for the
 *                      project's —, never a path of the server; {@code null}
 *                      for every other agent
 */
public record AgentDefinition(
        String name,
        String description,
        String instructions,
        ModelSettings modelSettings,
        List<ToolBinding> tools,
        int maxRounds,
        Map<String, Object> metadata,
        AgentSource source,
        String file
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

    /** @throws IllegalArgumentException naming every required field that is missing: the name and the model */
    public AgentDefinition {
        List<String> missing = new ArrayList<>();
        if (name == null || name.isBlank()) missing.add("name");
        if (modelSettings == null || modelSettings.model() == null || modelSettings.model().isBlank()) {
            missing.add("model");
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("AgentDefinition is missing: " + String.join(", ", missing));
        }
        tools = tools == null ? List.of() : List.copyOf(tools);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        source = source == null ? AgentSource.INLINE : source;
        file = file == null || file.isBlank() ? null : file;
    }

    /**
     * The way to write an agent: name and model are required; the rest defaults to no description, no
     * instructions, no tools, every skill in reach, nobody to hand a task to and
     * {@value #DEFAULT_MAX_ROUNDS} rounds, and is set with the {@code with…} methods.
     *
     * @param model the name of a model configuration
     */
    public static AgentDefinition of(String name, String model) {
        return new AgentDefinition(name, "", "", ModelSettings.of(model), List.of(), DEFAULT_MAX_ROUNDS, Map.of(),
                AgentSource.INLINE, null);
    }

    /** This agent under another name, the rest kept. */
    public AgentDefinition withName(String name) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
    }

    /** This agent with another description of when to use it, the rest kept. */
    public AgentDefinition withDescription(String description) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
    }

    /** This agent with other instructions, the rest kept. */
    public AgentDefinition withInstructions(String instructions) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
    }

    /** This agent on another model, by the name of its configuration, the rest of its model settings kept. */
    public AgentDefinition withModel(String model) {
        return withModelSettings(modelSettings.withModel(model));
    }

    /** This agent with all of these model settings at once; they must name a model. */
    public AgentDefinition withModelSettings(ModelSettings modelSettings) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
    }

    /**
     * This agent with exactly these tools, by name, each offered at once, in place of the bindings it
     * had before; an empty list is none.
     */
    public AgentDefinition withTools(List<String> toolNames) {
        return withToolBindings(toolNames.stream().distinct().map(ToolBinding::of).toList());
    }

    /** {@link #withTools(List)} with the names given one by one. */
    public AgentDefinition withTools(String... toolNames) {
        return withTools(List.of(toolNames));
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
        return new AgentDefinition(name, description, instructions, modelSettings, bindings, maxRounds, metadata, source, file);
    }

    /** {@link #withToolBindings(List)} with the bindings given one by one. */
    public AgentDefinition withToolBindings(ToolBinding... bindings) {
        return withToolBindings(List.of(bindings));
    }

    /** This agent able to hand a task to exactly these agents, by name; an empty list is nobody. */
    public AgentDefinition withSubAgents(List<String> agentNames) {
        return withMetadata(SUB_AGENT, List.copyOf(agentNames));
    }

    /** {@link #withSubAgents(List)} with the names given one by one. */
    public AgentDefinition withSubAgents(String... agentNames) {
        return withSubAgents(List.of(agentNames));
    }

    /**
     * This agent with exactly these skills in reach, by name; an empty list is none.
     * {@link #withEverySkill} undoes the choice.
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

    /** This agent allowed another number of model rounds per turn, the rest kept. */
    public AgentDefinition withMaxRounds(int maxRounds) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
    }

    /**
     * This agent with another value under {@code key} of its metadata; {@code null} takes the entry
     * away. How a capability's setting is changed without knowing the rest of the agent.
     */
    public AgentDefinition withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        if (value == null) {
            changed.remove(key);
        } else {
            changed.put(key, value);
        }
        return withMetadata(changed);
    }

    /** This agent with exactly this metadata in place of what was there; for whoever reads an agent from storage. */
    public AgentDefinition withMetadata(Map<String, ?> metadata) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, Map.copyOf(metadata),
                source, file);
    }

    /** This agent as it came from {@code source}, the rest kept; for whoever supplies agents, never their callers. */
    public AgentDefinition withSource(AgentSource source) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source,
                file);
    }

    /** This agent as read from {@code file}, the rest kept; {@code null} for none. For the directory readers alone. */
    public AgentDefinition withFile(String file) {
        return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata, source, file);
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

    /** Whether the agent may use the tool at all, offered at once or not. */
    public boolean uses(String toolName) {
        return binding(toolName).isPresent();
    }

    /**
     * The tool this agent offers under {@code name}: the tool of its binding of that name, else the name
     * itself. Only right for the agent the offer was made from, the user's own bindings included.
     */
    public String toolNameOf(String name) {
        return binding(name).map(ToolBinding::toolName).orElse(name);
    }

    /** How this agent uses the tool; empty when it does not name it. */
    public Optional<ToolBinding> binding(String toolName) {
        return tools.stream().filter(tool -> tool.name().equals(toolName)).findFirst();
    }
}

package ai.mindconnect.agent.loop.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What an agent is: its instructions, the model it runs on, the tools it may
 * use. Written with {@link #builder()}. A value — where it is kept and how it is found is an
 * {@code AgentResolver}'s business.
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
        tools = List.copyOf(tools);
        metadata = Map.copyOf(metadata);
    }

    /**
     * The way to write an agent: name and model are required; the rest defaults to no description, no
     * instructions, no tools, every skill in reach, nobody to hand a task to and
     * {@value #DEFAULT_MAX_ROUNDS} rounds.
     */
    public static Builder builder() {
        return new Builder();
    }

    /** A builder holding this agent: how a copy with something changed is made. */
    public Builder toBuilder() {
        return new Builder().name(name).description(description).instructions(instructions)
                .modelSettings(modelSettings).toolBindings(tools).maxRounds(maxRounds).metadata(metadata);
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

    /** Collects what an agent sets; {@link #build()} checks it. Each setter replaces what was set before. */
    public static final class Builder {

        private String name;
        private String description = "";
        private String instructions = "";
        private ModelSettings modelSettings = ModelSettings.NONE;
        private List<ToolBinding> tools = List.of();
        private int maxRounds = DEFAULT_MAX_ROUNDS;
        private Map<String, Object> metadata = new HashMap<>();

        private Builder() {
        }

        /** What the agent is called and found by; required. */
        public Builder name(String name) {
            this.name = name;
            return this;
        }

        /** When to use the agent. */
        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder instructions(String instructions) {
            this.instructions = instructions;
            return this;
        }

        /** The model, by the name of its configuration, the rest of the model settings kept; required. */
        public Builder model(String model) {
            return modelSettings(new ModelSettings(model, modelSettings.temperature(), modelSettings.maxOutputTokens(),
                    modelSettings.reasoningEffort(), modelSettings.extra()));
        }

        /** All of the agent's model settings at once; they must name a model. */
        public Builder modelSettings(ModelSettings modelSettings) {
            this.modelSettings = modelSettings;
            return this;
        }

        /** Exactly these tools, by name, each offered at once, in place of the bindings before; empty is none. */
        public Builder tools(List<String> toolNames) {
            return toolBindings(toolNames.stream().distinct().map(ToolBinding::of).toList());
        }

        /** {@link #tools(List)} with the names given one by one. */
        public Builder tools(String... toolNames) {
            return tools(List.of(toolNames));
        }

        /**
         * Exactly these bindings in place of the ones before: the way to name a tool that asks first, is
         * offered only after a search or carries a description of its own
         * ({@code ToolBinding.of("deploy").withNeedsApproval(true)}, {@code ToolBinding.deferred("search")}),
         * or one tool under another name with parameters fixed in advance
         * ({@code ToolBinding.of("search_contracts").forTool("search_archive").withFixedParameter("collection", "contracts")}).
         * {@link #tools} is the short form for tools offered at once; it replaces the bindings as this does,
         * so a plain tool beside a configured one is named here too, as {@code ToolBinding.of("glob")}.
         */
        public Builder toolBindings(List<ToolBinding> bindings) {
            this.tools = bindings;
            return this;
        }

        /** {@link #toolBindings(List)} with the bindings given one by one. */
        public Builder toolBindings(ToolBinding... bindings) {
            return toolBindings(List.of(bindings));
        }

        /** Able to hand a task to exactly these agents, by name; an empty list is nobody. */
        public Builder subAgents(List<String> agentNames) {
            return metadata(SUB_AGENT, List.copyOf(agentNames));
        }

        /** {@link #subAgents(List)} with the names given one by one. */
        public Builder subAgents(String... agentNames) {
            return subAgents(List.of(agentNames));
        }

        /** Exactly these skills in reach, by name; an empty list is none. {@link #everySkill} undoes the choice. */
        public Builder skills(List<String> skillNames) {
            return metadata(SKILL, List.copyOf(skillNames));
        }

        /** {@link #skills(List)} with the names given one by one. */
        public Builder skills(String... skillNames) {
            return skills(List.of(skillNames));
        }

        /** Every skill in reach, also one added later, as for an agent that never picked any. */
        public Builder everySkill() {
            return metadata(SKILL, null);
        }

        /** The model rounds one turn may take. */
        public Builder maxRounds(int maxRounds) {
            this.maxRounds = maxRounds;
            return this;
        }

        /**
         * Another value under {@code key} of the metadata; {@code null} takes the entry away. How a
         * capability's setting is changed without knowing the rest of the agent.
         */
        public Builder metadata(String key, Object value) {
            if (value == null) {
                metadata.remove(key);
            } else {
                metadata.put(key, value);
            }
            return this;
        }

        /** Exactly this metadata in place of what was there; for whoever reads an agent from storage. */
        public Builder metadata(Map<String, ?> metadata) {
            this.metadata = new HashMap<>(metadata);
            return this;
        }

        /** @throws IllegalArgumentException naming every required field that is missing */
        public AgentDefinition build() {
            return new AgentDefinition(name, description, instructions, modelSettings, tools, maxRounds, metadata);
        }
    }
}

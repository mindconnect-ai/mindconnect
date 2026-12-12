package ai.mindconnect.agent.loop.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.common.Facade;
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Puts an agent loop together. The program says once which model, tools, skills, agents and
 * rules there are; the loop runs either the agent it is given, which takes its share — the
 * tools it names, the skills it picks, the sub-agents it may call — or, given only
 * instructions, an agent that may use everything there is.
 *
 * <pre>{@code
 * try (AgentLoop loop = new AgentLoopBuilder()
 *         .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
 *                 .withApiKey(System.getenv("OPENAI_API_KEY")))
 *         .instructions("You are a helpful assistant.")
 *         .tool(currentTime)
 *         .build()) {
 *     System.out.println(loop.ask(new InMemoryTurnJournal(), "What time is it in Tokyo?"));
 * }
 * }</pre>
 *
 * <p>The adapters that bring more than the loop are optional dependencies of this module; a
 * method that needs a missing one fails at once, naming the artifact to add. What {@link #build}
 * returns closes what was made for it and the tool resolvers it was handed.
 *
 * <p>It offers the methods of {@code SessionRuntimeBuilder} but the ones only sessions have.
 */
@Facade
public final class AgentLoopBuilder {

    private final List<ToolResolver> toolResolvers = new ArrayList<>();
    private final List<Tool> tools = new ArrayList<>();
    /**
     * The built-in tools, each as what makes its resolver from the settings: not as {@code BuiltInTools},
     * whose module is optional and must stay untouched unless {@link #builtInTools} is called.
     */
    private final List<Function<Function<Setting<?>, Object>, ToolResolver>> builtInTools = new ArrayList<>();
    /** The values of settings given in code, by key: what the built-in tools read. */
    private final Map<String, Object> settingValues = new LinkedHashMap<>();
    private final List<SkillResolver> skillResolvers = new ArrayList<>();
    private final List<SkillDefinition> skills = new ArrayList<>();
    private final List<AgentResolver> agentResolvers = new ArrayList<>();
    private final List<PermissionRule> permissionRules = new ArrayList<>();
    private final Map<String, Supplier<?>> promptVariables = new LinkedHashMap<>();
    /** What was made here or handed over and may be closed: the loop closes it with itself. */
    private final List<AutoCloseable> owned = new ArrayList<>();
    private final List<LlmConfig> configs = new ArrayList<>();
    private LlmChatGateway chatGateway;
    private String defaultModel;
    private ModelGateway modelGateway;
    private AgentDefinition agent;
    private String instructions;
    /** What was chosen for the tools no rule covers; empty: a tool that changes things asks, the others run. */
    private PermissionMode permissionMode = PermissionMode.DEFAULT;
    private PromptRenderer promptRenderer = (template, variables) -> template;

    /**
     * The models the configs describe, through our models on an LLM runtime of its own that the
     * loop closes: an agent or sub-agent runs on the config its model settings name, a loop without an
     * agent on the first config, or on the one {@link #defaultModel} names. Any provider's config fits.
     * Needs {@code mc-agent-loop-llm}, {@code mc-llm-builder} and {@code mc-llm-model-standard} on the class path.
     */
    public AgentLoopBuilder model(LlmConfig... config) {
        LoopAdapterFactory.requireLlmModel();
        this.configs.addAll(List.of(config));
        return this;
    }

    /**
     * The model through an LLM chat gateway built elsewhere, over a store of configs, say; an agent
     * runs on the config its model settings name, a loop without an agent on {@link #defaultModel}.
     * Needs {@code mc-agent-loop-llm} on the class path.
     */
    public AgentLoopBuilder chatGateway(LlmChatGateway gateway) {
        LoopAdapterFactory.requireChatGateway();
        this.chatGateway = gateway;
        return this;
    }

    /**
     * The default config, with {@link #chatGateway} or {@link #model}: what a loop without an agent runs on,
     * and the model of an agent file that names none.
     */
    public AgentLoopBuilder defaultModel(String configName) {
        this.defaultModel = configName;
        return this;
    }

    /**
     * The model behind the loop's own port, written by the program: a test's script, an
     * adapter of one's own; an agent's model settings travel with each call. Needs nothing more.
     */
    public AgentLoopBuilder modelGateway(ModelGateway gateway) {
        this.modelGateway = gateway;
        return this;
    }

    /** The instructions of a loop that names no agent: it may use every tool, skill and agent there is. */
    public AgentLoopBuilder instructions(String instructions) {
        this.instructions = instructions;
        return this;
    }

    /** The agent the loop runs: its instructions, model settings, tools, skills and sub-agents. */
    public AgentLoopBuilder turnAgent(AgentDefinition agent) {
        this.agent = agent;
        return this;
    }

    /**
     * Tools written by the program. An agent is offered the ones it names, each as its binding shapes
     * it: under another name ({@code ToolBinding.forTool}), with parameters fixed or required, in a
     * description of its own — as the tool registry of an installation does.
     */
    public AgentLoopBuilder tool(Tool... tool) {
        this.tools.addAll(List.of(tool));
        return this;
    }

    /** Where tools come from besides the ones given one by one; closed with the loop when it can be. */
    public AgentLoopBuilder toolResolver(ToolResolver resolver) {
        toolResolvers.add(resolver);
        owned.add(() -> {
            if (resolver instanceof AutoCloseable closeable) closeable.close();
        });
        return this;
    }

    /**
     * Our tools — bash, files, web — working below a directory: {@code BuiltInTools.in(workspace)},
     * with {@code .only("bash", "file_read")} for a loop that names no agent. What they read, such
     * as {@code WebSearchToolFactory.API_KEY}, is said with {@link #setting}. Needs {@code mc-agent-loop-tools}.
     */
    public AgentLoopBuilder builtInTools(BuiltInTools tools) {
        builtInTools.add(tools::resolver);
        return this;
    }

    /**
     * A setting the built-in tools read, such as {@code setting(WebSearchToolFactory.API_KEY, key)}:
     * the loop has no plugin registry, so the values are kept here. One not given, or given as
     * {@code null} — an environment variable that is not set — has its default.
     */
    public <T> AgentLoopBuilder setting(Setting<T> setting, T value) {
        if (value == null) {
            settingValues.remove(setting.key());
        } else {
            settingValues.put(setting.key(), value);
        }
        return this;
    }

    /** The tools of MCP servers, such as {@code McpServer.process("fs", "npx", …)}; needs {@code mc-agent-tools-mcp}. */
    public AgentLoopBuilder mcpServer(McpServer... server) {
        return toolResolver(LoopAdapterFactory.mcpTool(List.of(server)));
    }

    public AgentLoopBuilder skill(SkillDefinition... skill) {
        this.skills.addAll(List.of(skill));
        return this;
    }

    /** Skills from elsewhere than code. */
    public AgentLoopBuilder skillResolver(SkillResolver resolver) {
        skillResolvers.add(resolver);
        return this;
    }

    /** Skills from a directory of {@code SKILL.md} files, one directory per skill. */
    public AgentLoopBuilder skillDirectory(Path directory) {
        return skillResolver(new DirectorySkillResolver(directory));
    }

    /**
     * An agent other agents can find by name: one an agent may hand a task to when it names it
     * ({@code AgentDefinition.withSubAgents}); from a directory:
     * {@link #agentDirectory}. It is not what answers — that is the turn agent
     * ({@link #turnAgent}) or the agent a session is opened with.
     */
    public AgentLoopBuilder agent(AgentDefinition... agent) {
        return agentResolver(AgentResolver.of(agent));
    }

    /** The agents an agent may hand a task to, as far as it names them. */
    public AgentLoopBuilder agentResolver(AgentResolver resolver) {
        agentResolvers.add(resolver);
        return this;
    }

    /** Agents from a directory of agent files; one whose file names no model runs on the default model. */
    public AgentLoopBuilder agentDirectory(Path directory) {
        return agentResolver(new DirectoryAgentResolver(directory, AgentSource.INLINE, null,
                () -> new ModelChoice(configs, chatGateway, defaultModel, modelGateway).defaultConfig()));
    }

    /**
     * Whether a tool runs, waits for a person or is not there; of the rules that cover a tool the
     * strongest holds, whatever their order: deny, ask, allow. A rule names a tool, never an alias.
     */
    public AgentLoopBuilder permissionRule(PermissionRule... rule) {
        permissionRules.addAll(List.of(rule));
        return this;
    }

    /**
     * What holds for a tool where no rule decides — not a {@link PermissionRule#ANY} rule, which would cover
     * every tool and, as a deny or an ask, beat every allow. {@link PermissionMode#DEFAULT} unless said
     * otherwise: a tool that says it changes things ({@code Tool.needsApproval()}) asks and every other runs.
     */
    public AgentLoopBuilder permissionMode(PermissionMode mode) {
        this.permissionMode = mode;
        return this;
    }

    /**
     * How instructions written as a template become what the model reads, such as
     * {@code new PebblePromptRenderer()} of {@code mc-agent-loop-pebble}; rendered on every model
     * call with the {@link #promptVariable}s. Without one the instructions are read as written.
     */
    public AgentLoopBuilder promptRenderer(PromptRenderer renderer) {
        this.promptRenderer = renderer;
        return this;
    }

    /** A value the instructions may name, asked on every model call: the date, the user's name. */
    public AgentLoopBuilder promptVariable(String name, Supplier<?> value) {
        promptVariables.put(name, value);
        return this;
    }

    /**
     * @throws IllegalStateException without a model or with it given more than one way (see {@link ModelChoice}),
     *                               with neither an agent nor instructions, or when a binding of the agent or
     *                               one of its sub-agents shapes a tool the builder does not have; a sub-agent
     *                               found only when it is called fails then
     */
    public AgentLoop build() {
        ModelChoice choice = new ModelChoice(configs, chatGateway, defaultModel, modelGateway);
        choice.check();
        if (!choice.isGiven()) {
            throw new IllegalStateException("A loop needs a model: call model(LlmConfig...), "
                    + "chatGateway(LlmChatGateway) or modelGateway(ModelGateway) before build()");
        }
        if (agent == null && instructions == null) {
            throw new IllegalStateException("A loop needs an agent or instructions: call turnAgent(...) or "
                    + "instructions(...) before build()");
        }
        // What this loop is made of is gathered here, not in the builder's fields: a second build()
        // makes its own built-in tools and model, and neither loop closes what the other holds.
        List<AutoCloseable> closing = new ArrayList<>(owned);
        // Tools given one by one win over resolvers, as in a session.
        List<ToolResolver> every = new ArrayList<>();
        every.add(ToolResolver.of(List.copyOf(tools)));
        every.addAll(toolResolvers);
        builtInTools.forEach(made -> {
            ToolResolver resolver = made.apply(setting ->
                    settingValues.getOrDefault(setting.key(), setting.defaultValue()));
            every.add(resolver);
            if (resolver instanceof AutoCloseable closeable) closing.add(closeable);
        });
        List<SkillResolver> everySkill = new ArrayList<>(skillResolvers);
        everySkill.add(SkillResolver.of(skills.toArray(SkillDefinition[]::new)));
        PromptRenderer renderer = promptRenderer;
        Map<String, Supplier<?>> variables = Map.copyOf(promptVariables);
        AgentLoopFactory factory = new AgentLoopFactory(model(choice, closing), ToolResolver.combined(every),
                SkillResolver.combined(everySkill), AgentResolver.combined(List.copyOf(agentResolvers)),
                permissionRules, permissionMode, template -> renderer.render(template, valuesOf(variables)));
        if (agent != null) {
            AgentResolver agentResolver = AgentResolver.combined(List.copyOf(agentResolvers));
            List<AgentDefinition> named = new ArrayList<>(List.of(agent));
            agent.subAgents().forEach(name -> agentResolver.resolve(name).ifPresent(named::add));
            named.forEach(factory::toolsOf);
            new UnnamedToolWarning(() -> tools.stream().map(tool -> tool.definition().name()).toList()).check(named);
        }
        AgentLoop loop = agent != null ? factory.loopFor(agent) : factory.loopFor(instructions);
        return new OwningAgentLoop(loop, new CloseableGroup("the agent loop", closing));
    }

    /** The model the choice names; one made here from configs is closed with the loop. */
    private ModelGateway model(ModelChoice choice, List<AutoCloseable> closing) {
        if (modelGateway != null) return modelGateway;
        if (chatGateway != null) return LoopAdapterFactory.chatGateway(chatGateway, choice.defaultConfig());
        return LoopAdapterFactory.llmModel(configs, choice.defaultConfig(), closing);
    }

    private static Map<String, Object> valuesOf(Map<String, Supplier<?>> variables) {
        Map<String, Object> values = new LinkedHashMap<>();
        variables.forEach((name, value) -> values.put(name, value.get()));
        return values;
    }
}

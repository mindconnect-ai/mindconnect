package ai.mindconnect.agent.loop.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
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
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/**
 * Puts an agent loop together. The program says once which model, tools, skills, agents and
 * rules there are; the loop runs either the agent it is given, which takes its share — the
 * tools it names, the skills it picks, the sub-agents it may call — or, given only
 * instructions, an agent that may use everything there is.
 *
 * <pre>{@code
 * try (AgentLoop loop = new AgentLoopBuilder()
 *         .model(LlmConfig.builder()
 *                 .provider(StandardLlmModelProvider.OPENAI)
 *                 .model("gpt-5.4-mini")
 *                 .apiKey(System.getenv("OPENAI_API_KEY"))
 *                 .build())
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
 */
public final class AgentLoopBuilder {

    private final List<ToolResolver> toolResolvers = new ArrayList<>();
    private final List<Tool> tools = new ArrayList<>();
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
    private PromptRenderer promptRenderer = (template, variables) -> template;

    /**
     * The models the configs describe, through our models on an LLM runtime of its own that the
     * loop closes: an agent or sub-agent runs on the config its model settings name, one that names
     * none on the first config, or on the one {@link #defaultModel} names. Any provider's config fits.
     * Needs {@code mc-agent-loop-llm}, {@code mc-llm-builder} and {@code mc-llm-model-standard} on the class path.
     */
    public AgentLoopBuilder model(LlmConfig... config) {
        LoopAdapterFactory.requireLlmModel();
        this.configs.addAll(List.of(config));
        return this;
    }

    /**
     * The model through an LLM chat gateway built elsewhere, over a store of configs, say; an agent
     * runs on the config its model settings name, one that names none on {@link #defaultModel}.
     * Needs {@code mc-agent-loop-llm} on the class path.
     */
    public AgentLoopBuilder chatGateway(LlmChatGateway gateway) {
        LoopAdapterFactory.requireChatGateway();
        this.chatGateway = gateway;
        return this;
    }

    /** The config an agent runs on when its model settings name none, with {@link #chatGateway} or {@link #model}. */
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
    public AgentLoopBuilder agent(AgentDefinition agent) {
        this.agent = agent;
        return this;
    }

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
     * The tools of a tool registry over the {@code mc-agent-tools-*} modules on the classpath — bash,
     * files, web — that {@code offered} lets through, working below {@code workingDirectory}, such as
     * {@code List.of("bash", "file_read")::contains}; {@code settings} are what the tools read by key,
     * such as {@code tavilyApiKey}. Built as a {@code ToolRegistryResolver}; needs {@code mc-agent-loop-tools}.
     */
    public AgentLoopBuilder toolPlugin(Path workingDirectory, Map<String, String> settings, Predicate<String> offered) {
        return toolResolver(LoopAdapterFactory.pluginTool(workingDirectory, settings, offered));
    }

    /** The tools of MCP servers, such as {@code McpServer.process("fs", "npx", …)}; needs {@code mc-agent-tools-mcp}. */
    public AgentLoopBuilder mcpServer(McpServer... server) {
        return toolResolver(LoopAdapterFactory.mcpTool(List.of(server)));
    }

    public AgentLoopBuilder skill(SkillDefinition skill) {
        this.skills.add(skill);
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

    /** The agents an agent may hand a task to, as far as it names them. */
    public AgentLoopBuilder agentResolver(AgentResolver resolver) {
        agentResolvers.add(resolver);
        return this;
    }

    /** Agents from a directory of agent files. */
    public AgentLoopBuilder agentDirectory(Path directory) {
        return agentResolver(new DirectoryAgentResolver(directory));
    }

    /** Whether a tool runs, waits for a person or is not there; the first rule that covers a tool decides. */
    public AgentLoopBuilder permissionRule(PermissionRule... rule) {
        permissionRules.addAll(List.of(rule));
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
     *                               or with neither an agent nor instructions
     */
    public AgentLoop build() {
        ModelChoice choice = new ModelChoice(configs, chatGateway, defaultModel, modelGateway);
        choice.check();
        if (!choice.isGiven()) {
            throw new IllegalStateException("A loop needs a model: call model(LlmConfig...), "
                    + "chatGateway(LlmChatGateway) or modelGateway(ModelGateway) before build()");
        }
        if (agent == null && instructions == null) {
            throw new IllegalStateException("A loop needs an agent or instructions: call agent(...) or "
                    + "instructions(...) before build()");
        }
        List<ToolResolver> every = new ArrayList<>(toolResolvers);
        every.add(ToolResolver.of(List.copyOf(tools)));
        List<SkillResolver> everySkill = new ArrayList<>(skillResolvers);
        everySkill.add(SkillResolver.of(skills.toArray(SkillDefinition[]::new)));
        PromptRenderer renderer = promptRenderer;
        Map<String, Supplier<?>> variables = Map.copyOf(promptVariables);
        AgentLoopFactory factory = new AgentLoopFactory(model(choice), ToolResolver.combineToolResolvers(every),
                SkillResolver.combinedResolver(everySkill), AgentResolver.combinedResolver(List.copyOf(agentResolvers)),
                permissionRules, template -> renderer.render(template, valuesOf(variables)));
        AgentLoop loop = agent != null ? factory.loopFor(agent) : factory.loopFor(instructions);
        return new OwningAgentLoop(loop, new CloseableGroup("the agent loop", owned));
    }

    /** The model the choice names; one made here from configs is closed with the loop. */
    private ModelGateway model(ModelChoice choice) {
        if (modelGateway != null) return modelGateway;
        if (chatGateway != null) return LoopAdapterFactory.chatGateway(chatGateway, choice.defaultConfig());
        ModelGateway llm = LoopAdapterFactory.llmModel(configs, choice.defaultConfig());
        owned.add((AutoCloseable) llm);
        return llm;
    }

    private static Map<String, Object> valuesOf(Map<String, Supplier<?>> variables) {
        Map<String, Object> values = new LinkedHashMap<>();
        variables.forEach((name, value) -> values.put(name, value.get()));
        return values;
    }
}

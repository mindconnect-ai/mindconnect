package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import java.nio.file.Path;
import java.util.function.Supplier;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tools.mcp.McpServer;
import ai.mindconnect.common.Facade;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Puts a session runtime together in this process. Without a word it is complete but for the
 * model: sessions kept in memory, every default plugin on, a tool that only reads running and one
 * that changes things asking, unless a rule says otherwise. Everything a caller says here either hands something over — a sub-agent, a tool, a
 * rule — or swaps a part. The parts a loop has are named as {@code AgentLoopBuilder} names them.
 *
 * <pre>{@code
 * try (SessionRuntime runtime = new SessionRuntimeBuilder()
 *         .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
 *                 .withApiKey(System.getenv("OPENAI_API_KEY")))
 *         .tool(currentTime)
 *         .build();
 *      SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
 *     System.out.println(session.ask("What time is it in Tokyo?"));
 * }
 * }</pre>
 *
 * <p>The adapters that bring more than the runtime are optional dependencies of this module; a
 * method that needs a missing one fails at once, naming the artifact to add.
 */
@Facade
public final class SessionRuntimeBuilder {

    private final SessionPart part = new SessionPart();

    /**
     * The models the configs describe, through the LLM gateway and our models, installed as a server
     * installs them ({@code LlmGatewayPlugin}, {@code ModelGatewayPlugin}) with the configs in the
     * configuration store the LLM area keeps in memory; the runtime closes the model bundle. An agent or
     * sub-agent runs on the config its model settings name; the runtime's own work without an agent on the
     * first config, or on the one {@link #defaultModel} names. Needs {@code mc-llm-model-standard} on the class path,
     * unless a plugin of the program provides an {@code LlmModelBundle}.
     */
    public SessionRuntimeBuilder model(LlmConfig... config) {
        part.configs.addAll(List.of(config));
        return this;
    }

    /**
     * The model through an LLM chat gateway built elsewhere, over a store of configs, say; an agent
     * runs on the config its model settings name, work without an agent on {@link #defaultModel}.
     * Needs nothing more: the gateway's adapter comes with this module.
     */
    public SessionRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        part.chatGateway = gateway;
        return this;
    }

    /**
     * The default config, with {@link #chatGateway}, {@link #model} or a model a plugin provides: the model of
     * an agent file that names none, the one a host gives a new agent its creator names none for
     * ({@code DefaultModel}), and what the runtime's work without an agent runs on.
     */
    public SessionRuntimeBuilder defaultModel(String configName) {
        part.defaultModel = configName;
        return this;
    }

    /**
     * The model behind the loop's own port, written by the program: a test's script, an adapter of
     * one's own; an agent's model settings travel with each call. Needs nothing more.
     */
    public SessionRuntimeBuilder modelGateway(ModelGateway gateway) {
        part.modelGateway = gateway;
        return this;
    }

    /**
     * An agent other agents can find by name: one an agent may hand a task to when it names it
     * ({@code AgentDefinition.withSubAgents}), or name as its reviewer; from a directory:
     * {@link #agentDirectory}. It is not what answers — that is the turn agent
     * ({@code AgentLoopBuilder.turnAgent}) or the agent a session is opened with.
     */
    public SessionRuntimeBuilder agent(AgentDefinition... agent) {
        part.agents.addAll(List.of(agent));
        return this;
    }

    /**
     * Tools written by the program, the same in every session. An agent is offered the ones it names,
     * each as its binding shapes it — under another name, with parameters fixed or required, in a
     * description of its own — as the tool registry of an installation does, and so for the tools of
     * {@link #toolResolver} and {@link #builtInTools}. A binding that shapes a tool no source of the
     * runtime has fails the agent's first turn, the first point where the agent and every tool are known.
     */
    public SessionRuntimeBuilder tool(Tool... tool) {
        part.tools.addAll(List.of(tool));
        return this;
    }

    /**
     * Tools that are the same in every session: the very resolver a bare loop is given. An agent
     * is offered the ones its definition names; which calls ask first is said with
     * {@link #permissionRule}. Closed with the runtime when it can be.
     */
    public SessionRuntimeBuilder toolResolver(ToolResolver resolver) {
        part.toolResolvers.add(SessionToolResolver.of(resolver));
        part.own(resolver);
        return this;
    }

    /**
     * Where tools come from per session, such as the MCP servers of {@link #mcpServer}.
     * The runtime asks each for the tools an agent may use, and closes each that can be
     * closed when it is closed.
     */
    public SessionRuntimeBuilder toolResolver(SessionToolResolver... resolver) {
        for (SessionToolResolver given : resolver) {
            part.toolResolvers.add(given);
            part.own(given);
        }
        return this;
    }

    /**
     * Our tools — bash, files, web — working below a directory, the same in every session:
     * {@code BuiltInTools.in(workspace)}. An agent is offered the ones its definition names; what
     * they read, such as {@code WebSearchToolFactory.API_KEY}, is a {@link #setting} like any
     * plugin's. Closed with the runtime. Needs {@code mc-agent-loop-tools}.
     */
    public SessionRuntimeBuilder builtInTools(BuiltInTools tools) {
        part.addTools(tools);
        return this;
    }

    /** The tools of MCP servers, the same in every session; needs {@code mc-agent-tools-mcp}. */
    public SessionRuntimeBuilder mcpServer(McpServer... server) {
        return toolResolver(SessionAdapterFactory.mcpTool(List.of(server)));
    }

    public SessionRuntimeBuilder skill(SkillDefinition... skill) {
        part.skills.addAll(List.of(skill));
        return this;
    }

    /** Skills from somewhere other than code, as a bare loop reads them. */
    public SessionRuntimeBuilder skillResolver(SkillResolver resolver) {
        part.skillResolvers.add(resolver);
        return this;
    }

    /** Skills from a directory of {@code SKILL.md} files, one directory per skill. */
    public SessionRuntimeBuilder skillDirectory(Path directory) {
        return skillResolver(SessionAdapterFactory.skillDirectory(directory));
    }

    /** Agents from somewhere other than code, as a bare loop reads them. */
    public SessionRuntimeBuilder agentResolver(AgentResolver resolver) {
        part.agentResolvers.add(resolver);
        return this;
    }

    /** Agents from a directory of agent files; one whose file names no model runs on the default model. */
    public SessionRuntimeBuilder agentDirectory(Path directory) {
        return agentResolver(SessionAdapterFactory.agentDirectory(directory, () -> part.modelChoice().defaultConfig()));
    }

    public SessionRuntimeBuilder inputGuard(InputGuard guard) {
        part.inputGuards.add(guard);
        return this;
    }

    public SessionRuntimeBuilder outputGuard(OutputGuard guard) {
        part.outputGuards.add(guard);
        return this;
    }

    /**
     * Whether a tool runs, waits for a person or is not there; of the rules that cover a tool the
     * strongest holds, whatever their order: deny, ask every time, ask, allow.
     */
    public SessionRuntimeBuilder permissionRule(PermissionRule... rule) {
        part.permissionRules.addAll(List.of(rule));
        return this;
    }

    /**
     * What holds for a tool where no rule decides; {@link PermissionMode#DEFAULT} unless said otherwise: a
     * tool that says it changes things ({@code Tool.needsApproval()}) asks and every other runs.
     */
    public SessionRuntimeBuilder permissionMode(PermissionMode mode) {
        part.permissionMode(mode);
        return this;
    }

    /**
     * A plugin's setting given in code, such as {@code setting(SubAgentPlugin.MAX_DEPTH, 3)}: what an
     * installation says in its properties, said by the program, ahead of every setting source.
     * {@code null} — an environment variable that is not set — leaves it to the sources and the default.
     * Which settings there are: the {@code Setting} constants of the plugins and tools, and
     * {@code PluginRegistry.settings()} of a started runtime's {@link #registry}.
     */
    public <T> SessionRuntimeBuilder setting(Setting<T> setting, T value) {
        if (value == null) {
            part.settingValues.remove(setting);
        } else {
            part.settingValues.put(setting, value);
        }
        return this;
    }

    /**
     * A typed setting given in code, a record marked with {@code @SettingPrefix}, such as
     * {@code setting(PersistenceSetting.of(Persistence.POSTGRES))} or
     * {@code setting(DataSourceSetting.of(url, user, password))}: ahead of every setting source, each component
     * that is not {@code null}. Read with {@code SettingService}.
     */
    public SessionRuntimeBuilder setting(Object setting) {
        return setting((String) null, setting);
    }

    /**
     * A typed setting for one name given in code, such as
     * {@code setting("llm-traces", PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"))}: what
     * {@code persistence.llm-traces.*} says, ahead of every setting source; what it leaves {@code null} falls
     * back to the unnamed setting.
     */
    public SessionRuntimeBuilder setting(String name, Object setting) {
        part.typedSettings.add(new SessionPart.TypedSetting(name, setting));
        return this;
    }

    /**
     * How an agent's instructions, written as a template, become what the model reads —
     * {@code new PebblePromptRenderer()} of {@code mc-agent-loop-pebble}, say. Without one the
     * instructions are read as they are written.
     */
    public SessionRuntimeBuilder promptRenderer(PromptRenderer renderer) {
        part.promptRenderer = renderer;
        return this;
    }

    /** A value the instructions may name, asked whenever they are rendered: the date, the user's name. */
    public SessionRuntimeBuilder promptVariable(String name, Supplier<?> value) {
        part.promptVariables.put(name, value);
        return this;
    }

    /** Where "allow for good" is kept. */
    public SessionRuntimeBuilder approvalMemory(ApprovalMemory approvalMemory) {
        part.approvalMemory = approvalMemory;
        return this;
    }

    /**
     * Where the runtime keeps its files: the sessions and their messages on files under {@code directory},
     * so that a session outlives the program and is continued by its id. Without it every store stays in
     * memory unless a {@code PersistenceSetting} says otherwise; with it each store follows its
     * {@code PersistenceSetting}, on files unless set. The turns' task queue stays in
     * memory — a turn underway or waiting for an answer when the program ends does not outlive it —
     * unless a plugin provides another, such as {@code FileTaskQueuePlugin} of
     * {@code mc-agent-session-taskqueue-file}, which keeps it on files under the same directory.
     */
    public SessionRuntimeBuilder dataDirectory(Path directory) {
        part.dataDirectory = directory;
        return this;
    }

    /** One more plugin: another source of agents, a plugin of one's own. */
    public SessionRuntimeBuilder plugin(Plugin... plugin) {
        part.plugins.addAll(List.of(plugin));
        return this;
    }

    /** Leaves a default plugin out, e.g. {@code SessionTitleGeneratorPlugin.class} to save its model call. */
    public SessionRuntimeBuilder without(Class<? extends Plugin> plugin) {
        part.left.add(plugin);
        return this;
    }

    /**
     * Where the plugins' settings come from that the program does not give in code — an application's
     * properties, say: {@code key -> Optional.ofNullable(properties.getProperty("mindconnect." + key))}.
     * Read before any plugin is installed, so one may read its settings while it installs.
     */
    public SessionRuntimeBuilder settingSource(SettingSource source) {
        part.settingSource = source;
        return this;
    }

    /** As {@link PluginRegistry#preferPlugin}: which of the plugins added under one name is installed. */
    public SessionRuntimeBuilder preferPlugin(String name, String implementation) {
        part.registry.preferPlugin(name, implementation);
        return this;
    }

    /**
     * A plugin of the runtime itself, for a builder that builds on this one: installed where {@link #plugin}
     * puts it, but what the host's own plugins provide wins over its services.
     */
    public SessionRuntimeBuilder runtimePlugin(Plugin... plugin) {
        plugin(plugin);
        part.runtimePlugins.addAll(List.of(plugin));
        return this;
    }

    /**
     * The registry the runtime will be installed in, with every setting given — in code, by the
     * {@link #settingSource}, the data directory — and no plugin installed yet; the same registry each
     * time. For a builder that builds on this one and installs plugins of its own first.
     */
    public PluginRegistry registryWithSettings() {
        return SessionRuntimeFactory.registryWithSettings(part);
    }

    /**
     * The registry the runtime's plugins are installed in, for a host that asks it for more than
     * the runtime offers — the {@code SessionService} and the {@code TurnService} behind it, the
     * services its own plugins provide, an application's beans. The runtime starts it and closes it
     * with itself. A program that only runs sessions leaves it out. Given before {@link #preferPlugin}, which goes
     * to the registry at once.
     */
    public SessionRuntimeBuilder registry(PluginRegistry registry) {
        part.registry = registry;
        return this;
    }

    /**
     * The runtime with every plugin installed and none started: nothing migrated, no tool bound, no turn
     * run until {@link SessionRuntime#start()}. For a host that starts it once its own services are up.
     *
     * @throws IllegalStateException when nothing provides a model, or it was given more than one way
     */
    public SessionRuntime install() {
        return SessionRuntimeFactory.create(part);
    }

    /**
     * The runtime installed and started: {@link #install()}, then {@link SessionRuntime#start()}.
     *
     * @throws IllegalStateException when nothing provides a model, or it was given more than one way, or the
     *                               runtime cannot start
     */
    public SessionRuntime build() {
        SessionRuntime runtime = install();
        runtime.start();
        return runtime;
    }
}

package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * Puts one installation together in this process: sessions, stored agents, stored skills, users,
 * namespaces and the tools each user keeps in their own account, on files under the
 * {@link #dataDirectory data directory}; the management API over them; the tool registry with the
 * tools of the class path and the program's own; and the built-in tools — bash, files — working in
 * each session's working directory. The model is said as {@link SessionRuntimeBuilder} says it.
 *
 * <pre>{@code
 * try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
 *         .model(config)
 *         .dataDirectory(Path.of("/var/lib/agents"))
 *         .build()) {
 *     runtime.runIn(Scope.of(new Namespace("acme"), anna), () -> {
 *         Session session = runtime.sessionRuntime().sessionService()
 *                 .open(SessionSpec.of(anna, coder).inDirectory(project));
 *     });
 * }
 * }</pre>
 *
 * <p>One runtime serves many namespaces: {@link ManagementRuntime#runIn} says which one a call works
 * in; a call outside it works in the namespace {@code local}.
 *
 * <p>Beside the sessions every installation keeps the traces of its model calls, each session's todo
 * list and each user's memory, shows attached files and long tool results to the model, and migrates
 * its data to the version of the library the first time a namespace is used after the build
 * ({@code migrations.enabled} turns that off).
 *
 * <p>On the files under the data directory a later runtime over the same directory — the next
 * process of a command-line tool, say — goes on where this one stopped: the sessions and their
 * messages are there, and so is a turn that waits for an approval or an answer, with the order of
 * its session's turns, to be answered and finished there. A turn that was running when the process
 * died is failed when the next one starts; one running when the runtime was closed is handed back
 * and run again from its start. A finished turn is kept in the queue for an hour and then
 * forgotten; its messages stay with the session. The files are one process's at a time.
 *
 * <p>The files around a session — instruction files, skills, settings, a project's and the user's agents — are read only
 * where a method below switches them on: a server does not read the directories its users work in
 * unless it was told to.
 *
 * <p>Some methods of {@link SessionRuntimeBuilder} are not here, each for a reason. The tools of an
 * installation are the tool registry's, so that tool settings, permission rules and each user's own
 * tools apply to them: {@link #tool} stands for {@code tool}, and there is no
 * {@code toolResolver}, {@code tools(BuiltInTools)} — the built-in tools are on unless
 * {@link #userHomes} — or {@code mcpServer}. Directories of skills and agents are
 * {@link #skillFiles} and {@link #userAgents} in place of {@code skillDirectory} and
 * {@code agentDirectory}; skills and agents from elsewhere come from a {@link #plugin} that
 * contributes a {@code SessionSkillResolver} or a {@code SessionAgentResolver}, not from
 * {@code skillResolver} or {@code agentResolver}.
 */
public final class ManagementRuntimeBuilder {

    private final SessionRuntimeBuilder sessionRuntimeBuilder = new SessionRuntimeBuilder();
    private final ManagementPart part = new ManagementPart();

    /** As {@link SessionRuntimeBuilder#model}; needs {@code mc-llm-model-standard} on the class path. */
    public ManagementRuntimeBuilder model(LlmConfig... config) {
        sessionRuntimeBuilder.model(config);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#chatGateway}. */
    public ManagementRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        sessionRuntimeBuilder.chatGateway(gateway);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#defaultModel}. */
    public ManagementRuntimeBuilder defaultModel(String configName) {
        sessionRuntimeBuilder.defaultModel(configName);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#modelGateway}. */
    public ManagementRuntimeBuilder modelGateway(ModelGateway gateway) {
        sessionRuntimeBuilder.modelGateway(gateway);
        return this;
    }

    /**
     * Where the installation keeps its files, a folder per namespace below it: the one value of
     * every store's {@code data.base-dir}. Required.
     */
    public ManagementRuntimeBuilder dataDirectory(Path directory) {
        part.dataDirectory = directory;
        sessionRuntimeBuilder.setting(InstallationSetting.DATA_DIRECTORY, directory);
        return this;
    }

    /**
     * The standing instructions of {@code AGENTS.md} files in the system prompt: the user's in
     * {@code userDirectory}, the project's in each session's working directory, and where that is.
     */
    public ManagementRuntimeBuilder instructionFiles(Path userDirectory) {
        part.instructionDirectory = userDirectory;
        return this;
    }

    /**
     * Skills from {@code SKILL.md} files beside the stored ones: the user's below {@code userDirectory},
     * the project's below {@code .mindconnect/skills} of each session's working directory.
     */
    public ManagementRuntimeBuilder skillFiles(Path userDirectory) {
        part.skillDirectory = userDirectory;
        return this;
    }

    /**
     * Permission rules and model settings from {@code settings.json} files: the user's in
     * {@code userDirectory}, and the project's in {@code .mindconnect} of each session's working
     * directory, which may only narrow — its {@code ask} and {@code deny} apply, its {@code allow} and
     * model fields do not. An approval for always is written to the user's file, under the project,
     * and holds after a restart.
     */
    public ManagementRuntimeBuilder settingsFiles(Path userDirectory) {
        part.settingsDirectory = userDirectory;
        return this;
    }

    /**
     * The agents a project keeps in {@code .mindconnect/agents} of a session's working directory, as
     * sub-agents every agent of that session may hand a task to.
     */
    public ManagementRuntimeBuilder projectAgents() {
        part.projectAgents = true;
        return this;
    }

    /**
     * The agents the user keeps in {@code directory}, one {@code <name>.md} each in the format of a
     * project's, as sub-agents every agent may hand a task to; their tools are cut from the caller's.
     * A project's agent of the same name stands in for one of these.
     */
    public ManagementRuntimeBuilder userAgents(Path directory) {
        part.userAgentDirectory = directory;
        return this;
    }

    /**
     * Where the user's files and the data live, laid out as {@code DirectorySessionRuntimeBuilder} lays
     * out its home: the data in {@code data/}, the user's {@code AGENTS.md}, their skills in
     * {@code skills/}, their {@code settings.json} and their agents in {@code agents/}, and the
     * agents of each session's project — {@link #dataDirectory}, {@link #instructionFiles},
     * {@link #skillFiles}, {@link #settingsFiles}, {@link #userAgents} and {@link #projectAgents} at
     * once, for a program on one person's machine.
     */
    public ManagementRuntimeBuilder home(Path home) {
        return dataDirectory(home.resolve("data"))
                .instructionFiles(home)
                .skillFiles(home.resolve("skills"))
                .settingsFiles(home)
                .projectAgents()
                .userAgents(home.resolve("agents"));
    }

    /**
     * A server's directories: each user has a home below the data directory ({@code users.home} names
     * another), sessions work within it ({@code tools.working-dir-root}, {@code working-dirs.choice}),
     * and the instruction files, the skill files and a project's agents are read, at the places the
     * methods above name or else the settings {@code agent.instructions.user-dir} and
     * {@code agent.skills.user-dir}. The tools are then the registry's alone: the built-in tools are
     * not offered beside them.
     */
    public ManagementRuntimeBuilder userHomes() {
        part.userHomes = true;
        return this;
    }

    /** As {@link SessionRuntimeBuilder#agent}: an agent other agents can find by name, beside stored ones. */
    public ManagementRuntimeBuilder agent(AgentDefinition... agent) {
        sessionRuntimeBuilder.agent(agent);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#skill}: a skill of the program, beside the stored ones. */
    public ManagementRuntimeBuilder skill(SkillDefinition... skill) {
        sessionRuntimeBuilder.skill(skill);
        return this;
    }

    /**
     * A tool of the program, as {@link SessionRuntimeBuilder#tool}: offered to an agent that names it.
     * In a managed runtime it is a tool of the tool registry like the ones of the class path, so tool
     * settings and permission rules apply to it and it can be switched on for one user alone (the
     * user's own tools). {@link #build()} fails when a tool of the class path has the same name.
     */
    public ManagementRuntimeBuilder tool(Tool... tool) {
        part.registryTools.addAll(List.of(tool));
        return this;
    }

    /** As {@link SessionRuntimeBuilder#permissionRule}. */
    public ManagementRuntimeBuilder permissionRule(PermissionRule... rule) {
        sessionRuntimeBuilder.permissionRule(rule);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#unruledTools}. */
    public ManagementRuntimeBuilder unruledTools(PermissionEffect effect) {
        sessionRuntimeBuilder.unruledTools(effect);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#approvalMemory}. */
    public ManagementRuntimeBuilder approvalMemory(ApprovalMemory approvalMemory) {
        sessionRuntimeBuilder.approvalMemory(approvalMemory);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#inputGuard}. */
    public ManagementRuntimeBuilder inputGuard(InputGuard guard) {
        sessionRuntimeBuilder.inputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#outputGuard}. */
    public ManagementRuntimeBuilder outputGuard(OutputGuard guard) {
        sessionRuntimeBuilder.outputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#plugin}; installed after the installation's own. */
    public ManagementRuntimeBuilder plugin(Plugin... plugin) {
        part.plugins.addAll(List.of(plugin));
        return this;
    }

    /**
     * Where the installation keeps its data in place of the files under the data directory: plugins
     * that provide the stores of sessions, agents, skills, tool settings, traces, todo lists, user
     * memories and the migration log — and of the users and the namespaces, which are otherwise kept
     * on files beside them. Installed where the file stores would be, in the order added. Called
     * without a plugin: everything in memory. The turns' task queue is then in memory too, unless a
     * plugin provides another. The {@link #dataDirectory data directory} is required all the same.
     */
    public ManagementRuntimeBuilder store(Plugin... store) {
        if (part.stores == null) {
            part.stores = new ArrayList<>();
        }
        part.stores.addAll(List.of(store));
        return this;
    }

    /**
     * Leaves one of the installation's own plugins out — the users on files, say, or the task queue
     * on files ({@code FileTaskQueuePlugin}) — for a program that installs that part itself, with
     * {@link #plugin} where its order says, or into its {@link #registry} before. As
     * {@link SessionRuntimeBuilder#without} for a default plugin of the sessions: a program started
     * per command leaves out {@code SessionTitleGeneratorPlugin}, whose model call in the background
     * the end of the process would cut off. A plugin of the kind left out that the program hands
     * over with {@link #plugin} is installed all the same, at either level.
     */
    public ManagementRuntimeBuilder without(Class<? extends Plugin> plugin) {
        part.left.add(plugin);
        return this;
    }

    /**
     * The registry the installation is installed in, for a host that asks it for more than the
     * management API. Whatever the host installed into it before comes before the installation's
     * plugins. The runtime starts it and closes it with itself.
     */
    public ManagementRuntimeBuilder registry(PluginRegistry registry) {
        part.registry = registry;
        return this;
    }

    /**
     * Where a call works, in place of the calling thread's scope with the namespace {@code local} where
     * none is bound: a strict {@code ThreadBoundScopeSupplier} that refuses an unbound thread, or a
     * scope fixed to one namespace. The build runs in the namespace of the setting {@code namespace}.
     */
    public ManagementRuntimeBuilder scope(ScopeSupplier scope) {
        part.scope = scope;
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptRenderer}. */
    public ManagementRuntimeBuilder promptRenderer(PromptRenderer renderer) {
        sessionRuntimeBuilder.promptRenderer(renderer);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptVariable}. */
    public ManagementRuntimeBuilder promptVariable(String name, Supplier<?> value) {
        sessionRuntimeBuilder.promptVariable(name, value);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#setting}. */
    public <T> ManagementRuntimeBuilder setting(Setting<T> setting, T value) {
        sessionRuntimeBuilder.setting(setting, value);
        return this;
    }

    /**
     * @throws IllegalStateException without a data directory, or when nothing provides a model
     * @throws IllegalArgumentException when a {@link #tool} has the name of a tool of the class path
     */
    public ManagementRuntime build() {
        return ManagementRuntimeFactory.create(sessionRuntimeBuilder, part);
    }
}

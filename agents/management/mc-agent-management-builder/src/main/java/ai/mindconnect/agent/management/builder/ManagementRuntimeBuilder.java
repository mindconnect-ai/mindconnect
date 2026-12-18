package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.common.Facade;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * Puts one installation together in this process: sessions, stored agents, stored skills, users,
 * namespaces and the tools each user keeps in their own account, on files under the
 * {@link #dataDirectory data directory} unless a {@code PersistenceSetting} keeps a store in memory or in
 * Postgres; the management API over them; the tool registry with the
 * tools of the class path and the program's own; and the built-in tools — bash, files — working in
 * each session's working directory; the uploads, the files attached to a session, the workflows and
 * transcription. The model is said as {@link SessionRuntimeBuilder} says it.
 *
 * <pre>{@code
 * try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
 *         .model(config)
 *         .dataDirectory(Path.of("/var/lib/agents"))
 *         .build()) {
 *     ManagedSessionHandle session = runtime.in(Scope.of(new Namespace("acme"), anna))
 *             .openSession(SessionSpec.of(coder).inDirectory(project));
 *     session.ask("What does the build do?", interruption -> InterruptionAnswer.approve(interruption.id()));
 *     // the handle stays in acme, on anna's behalf
 * }
 * }</pre>
 *
 * <p>One runtime serves many namespaces: {@link LocalManagementRuntime#in} says which one the work is
 * done in, and for whom. A session handle keeps acting for whoever it was opened for.
 *
 * <p>On the files under the data directory a later runtime over the same directory goes on where
 * this one stopped, a turn that waits for an approval or an answer included. The files are one
 * process's at a time.
 *
 * <p>The files around a session — instruction files, skills, settings, a project's and the user's
 * agents — are read only where a method below switches them on: a server does not read the
 * directories its users work in unless it was told to.
 *
 * <p>Some {@link SessionRuntimeBuilder} methods are absent: tools come from the tool registry (no
 * {@code toolResolver}, {@code builtInTools}, {@code mcpServer}); other skills and agents than those of
 * {@link #skillDirectory} and {@link #agentDirectory} come from a {@link #plugin}.
 */
@Facade
public final class ManagementRuntimeBuilder {

    private final SessionRuntimeBuilder sessionRuntimeBuilder = new SessionRuntimeBuilder();
    private final ManagementPart part = new ManagementPart();

    /** As {@link SessionRuntimeBuilder#model}; needs {@code mc-llm-model-standard} on the class path. */
    public ManagementRuntimeBuilder model(LlmConfig... config) {
        sessionRuntimeBuilder.model(config);
        part.modelGiven = true;
        return this;
    }

    /** As {@link SessionRuntimeBuilder#chatGateway}. */
    public ManagementRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        sessionRuntimeBuilder.chatGateway(gateway);
        part.modelGiven = true;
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
        part.modelGiven = true;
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
        sessionRuntimeBuilder.setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, userDirectory.toString());
        return this;
    }

    /**
     * Skills from {@code SKILL.md} files beside the stored ones: the user's below {@code userDirectory},
     * the project's below {@code .mindconnect/skills} of each session's working directory.
     */
    public ManagementRuntimeBuilder skillDirectory(Path userDirectory) {
        part.skillDirectory = userDirectory;
        sessionRuntimeBuilder.setting(SkillFilePlugin.USER_SKILLS, userDirectory.toString());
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
        sessionRuntimeBuilder.setting(SettingsFilePlugin.USER_SETTINGS, userDirectory.toString());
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
    public ManagementRuntimeBuilder agentDirectory(Path directory) {
        part.userAgentDirectory = directory;
        sessionRuntimeBuilder.setting(UserAgentPlugin.USER_AGENTS, directory.toString());
        return this;
    }

    /**
     * The data and the files around a session, all below one home, for a program on one person's
     * machine.
     */
    public ManagementRuntimeBuilder home(Path home) {
        return dataDirectory(home.resolve("data"))
                .instructionFiles(home)
                .skillDirectory(home.resolve("skills"))
                .settingsFiles(home)
                .projectAgents()
                .agentDirectory(home.resolve("agents"));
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

    /** As {@link SessionRuntimeBuilder#permissionMode}. */
    public ManagementRuntimeBuilder permissionMode(PermissionMode mode) {
        sessionRuntimeBuilder.permissionMode(mode);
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
     * Leaves one of the installation's own plugins, or a default plugin of the sessions, out — for a
     * program that installs that part itself. A plugin of the kind left out that the program hands
     * over with {@link #plugin} is installed all the same.
     */
    public ManagementRuntimeBuilder without(Class<? extends Plugin> plugin) {
        part.left.add(plugin);
        return this;
    }

    /**
     * The registry the installation is installed in, for a host that asks it for more than the
     * management API. Whatever the host installed into it before comes before the installation's
     * plugins; where it provides an {@code LlmModelBundle} and no model is named here, the models are
     * those of the stored LLM configs. The runtime starts it, hands it out as {@code get(PluginRegistry.class)}
     * and closes it with itself.
     */
    public ManagementRuntimeBuilder registry(PluginRegistry registry) {
        sessionRuntimeBuilder.registry(registry);
        return this;
    }

    /** As {@link PluginRegistry#preferPlugin}: which of the plugins added under one name is installed. */
    public ManagementRuntimeBuilder preferPlugin(String name, String implementation) {
        sessionRuntimeBuilder.preferPlugin(name, implementation);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#settingSource}: where the settings not given in code come from. */
    public ManagementRuntimeBuilder settingSource(SettingSource source) {
        sessionRuntimeBuilder.settingSource(source);
        return this;
    }

    /**
     * The runtime's scope supplier, in place of {@code ScopeSupplier.withHome(Scope.local())}, which works
     * in any namespace a call names: a {@linkplain ScopeSupplier#strict() strict} one for a server, which
     * refuses an unbound thread and works in any namespace, or one with a {@linkplain ScopeSupplier#withHome
     * home}, which fixes the runtime to the home's namespace. The build runs in the home's namespace, else
     * in that of the setting {@code namespace}.
     */
    public ManagementRuntimeBuilder scope(ScopeSupplier scope) {
        if (!(scope instanceof ThreadBoundScopeSupplier one)) {
            throw new IllegalArgumentException("A runtime's scope is ScopeSupplier.withHome(…) or ScopeSupplier.strict()");
        }
        part.scope = one;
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
     * As {@link SessionRuntimeBuilder#setting(Object)}: a typed setting, such as
     * {@code PersistenceSetting.of(Persistence.POSTGRES)}, which moves every store of the installation.
     */
    public ManagementRuntimeBuilder setting(Object setting) {
        return setting((String) null, setting);
    }

    /**
     * As {@link SessionRuntimeBuilder#setting(String, Object)}: a typed setting for one name, such as
     * {@code setting("llm-traces", PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"))}.
     */
    public ManagementRuntimeBuilder setting(String name, Object setting) {
        sessionRuntimeBuilder.setting(name, setting);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#install}: the installation with every plugin installed and none
     * started, until {@link LocalManagementRuntime#start()}.
     *
     * @throws IllegalStateException without a data directory, or when nothing provides a model
     */
    public LocalManagementRuntime install() {
        return ManagementRuntimeFactory.create(sessionRuntimeBuilder, part);
    }

    /**
     * {@link #install()}, then {@link LocalManagementRuntime#start()}.
     *
     * @throws IllegalStateException without a data directory, or when nothing provides a model
     * @throws IllegalArgumentException when a {@link #tool} has the name of a tool of the class path
     */
    public LocalManagementRuntime build() {
        LocalManagementRuntime runtime = install();
        runtime.start();
        return runtime;
    }
}

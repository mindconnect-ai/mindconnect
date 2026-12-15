package ai.mindconnect.agent.session.directory.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.common.Facade;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * The session runtime whose set-up comes from directories: one home directory and the working
 * directory of each session. The home holds the user's {@code AGENTS.md}, their skills in
 * {@code skills/}, their agents in {@code agents/}, their permission rules and model settings in
 * {@code settings.json} and the sessions on files in {@code data/}. Every session reads the files
 * around it — the {@code AGENTS.md},
 * {@code .mindconnect/skills}, {@code .mindconnect/agents} and {@code .mindconnect/settings.json} of
 * its working directory — and the built-in tools work there. The project's agent or skill of a name
 * wins over the home's; the project's settings may only narrow. The user is
 * {@code SessionSpec.LOCAL_USER}, the one a session opened with {@code SessionSpec.of(agent)}
 * belongs to.
 *
 * <p>What survives a restart: the sessions and their messages, on files in the home's {@code data/},
 * and everything the files say. The turns' task queue is in memory, so a turn underway or waiting
 * for an approval when the program ends does not outlive it; the session it ran in is continued with
 * a new turn.
 *
 * <p>What a program adds in code comes on top: its own tools, skills, plugins, guards and settings.
 * Some methods of {@code SessionRuntimeBuilder} are not here, each for a reason: there is no
 * {@code mcpServer}, since the MCP client is a foreign library this module does not bring; no
 * {@code builtInTools(BuiltInTools)}, since every built-in tool is already on; no {@code approvalMemory},
 * since "allow for good" is kept in the home's settings file; no {@code dataDirectory} or
 * {@code store}, since the home decides; and no {@code skillResolver}, {@code agentResolver} or
 * {@code registry}. A program that needs one of those puts its runtime
 * together with {@code SessionRuntimeBuilder}.
 *
 * <pre>{@code
 * try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().model(config).agent(coder).build();
 *      SessionHandle session = runtime.openSession(SessionSpec.of(coder).inDirectory(project))) {
 *     session.ask("Fix the failing test.", interruption -> InterruptionAnswer.approve(interruption.id()));
 * }
 * }</pre>
 */
@Facade
public final class DirectorySessionRuntimeBuilder {

    /** What {@link #build} sets from the home; the home is moved with {@link #home}, not with a setting. */
    private static final Set<Setting<?>> HOME_SETTINGS = Set.of(InstallationSetting.DATA_DIRECTORY,
            DirectoryPromptPlugin.USER_INSTRUCTIONS, SkillFilePlugin.USER_SKILLS, SettingsFilePlugin.USER_SETTINGS,
            UserAgentPlugin.USER_AGENTS);

    private final SessionRuntimeBuilder sessionRuntimeBuilder = new SessionRuntimeBuilder();
    private final List<String> configNames = new ArrayList<>();
    /** Handed to the inner builder after the plugins of the home, so a service one provides replaces theirs. */
    private final List<Plugin> plugins = new ArrayList<>();
    private Path home = SettingsFilePlugin.DEFAULT_HOME;

    /** As {@link SessionRuntimeBuilder#model}; needs {@code mc-llm-model-standard} on the class path. */
    public DirectorySessionRuntimeBuilder model(LlmConfig... config) {
        sessionRuntimeBuilder.model(config);
        for (LlmConfig each : config) {
            configNames.add(each.name());
        }
        return this;
    }

    /** As {@link SessionRuntimeBuilder#chatGateway}. */
    public DirectorySessionRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        sessionRuntimeBuilder.chatGateway(gateway);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#defaultModel}; the {@code model} of the home's settings file lies over it. */
    public DirectorySessionRuntimeBuilder defaultModel(String configName) {
        sessionRuntimeBuilder.defaultModel(configName);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#modelGateway}. */
    public DirectorySessionRuntimeBuilder modelGateway(ModelGateway gateway) {
        sessionRuntimeBuilder.modelGateway(gateway);
        return this;
    }

    /** Where the user's files and the data live; {@code ~/.mindconnect} unless said otherwise. */
    public DirectorySessionRuntimeBuilder home(Path home) {
        this.home = home;
        return this;
    }

    /** As {@link SessionRuntimeBuilder#agent}: an agent other agents can find by name. */
    public DirectorySessionRuntimeBuilder agent(AgentDefinition... agent) {
        sessionRuntimeBuilder.agent(agent);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#permissionRule}; weighed with the rules of the settings files, the
     * strongest that covers a tool holding: a deny or ask given here holds against a file's allow.
     */
    public DirectorySessionRuntimeBuilder permissionRule(PermissionRule... rule) {
        sessionRuntimeBuilder.permissionRule(rule);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#tool}, beside the built-in tools; a tool given here wins a name it
     * shares with a built-in one.
     */
    public DirectorySessionRuntimeBuilder tool(Tool... tool) {
        sessionRuntimeBuilder.tool(tool);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#toolResolver(ToolResolver)}, beside the built-in tools. */
    public DirectorySessionRuntimeBuilder toolResolver(ToolResolver resolver) {
        sessionRuntimeBuilder.toolResolver(resolver);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#toolResolver(SessionToolResolver...)}, beside the built-in tools. */
    public DirectorySessionRuntimeBuilder toolResolver(SessionToolResolver... resolver) {
        sessionRuntimeBuilder.toolResolver(resolver);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#skill}, beside the skills of the home and the project; a skill given
     * here wins a name it shares with one of theirs.
     */
    public DirectorySessionRuntimeBuilder skill(SkillDefinition... skill) {
        sessionRuntimeBuilder.skill(skill);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#skillDirectory}: skills of another directory, beside the home's. */
    public DirectorySessionRuntimeBuilder skillDirectory(Path directory) {
        sessionRuntimeBuilder.skillDirectory(directory);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#agentDirectory}: agents of another directory, beside the home's. */
    public DirectorySessionRuntimeBuilder agentDirectory(Path directory) {
        sessionRuntimeBuilder.agentDirectory(directory);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#plugin}, installed after the plugins of the home: a service it
     * provides, such as a {@code SessionRepository}, replaces theirs; agents or skills it contributes
     * come below those of the files; what its {@code after} hook on {@code SessionHook.INSTRUCTIONS}
     * adds stands ahead of the user's and the project's {@code AGENTS.md}, the more specific last.
     */
    public DirectorySessionRuntimeBuilder plugin(Plugin... plugin) {
        plugins.addAll(List.of(plugin));
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#without}: leaves a default plugin out, also one of the home's,
     * such as {@code SessionTitleGeneratorPlugin}.
     */
    public DirectorySessionRuntimeBuilder without(Class<? extends Plugin> plugin) {
        sessionRuntimeBuilder.without(plugin);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#setting}, except for the settings that say where the home's files
     * are: those follow {@link #home}.
     *
     * @throws IllegalArgumentException for a setting of the home, such as the data directory
     */
    public <T> DirectorySessionRuntimeBuilder setting(Setting<T> setting, T value) {
        if (HOME_SETTINGS.contains(setting)) {
            throw new IllegalArgumentException("The setting " + setting.key() + " follows the home: call home(Path)");
        }
        sessionRuntimeBuilder.setting(setting, value);
        return this;
    }

    /** As {@link PluginRegistry#preferPlugin}: which of the plugins added under one name is installed. */
    public DirectorySessionRuntimeBuilder preferPlugin(String name, String implementation) {
        sessionRuntimeBuilder.preferPlugin(name, implementation);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#settingSource}: where the settings not given in code come from. */
    public DirectorySessionRuntimeBuilder settingSource(SettingSource source) {
        sessionRuntimeBuilder.settingSource(source);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#setting(Object)}: a typed setting, such as a {@code PersistenceSetting}. */
    public DirectorySessionRuntimeBuilder setting(Object setting) {
        sessionRuntimeBuilder.setting(setting);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#setting(String, Object)}: a typed setting for one name, such as one store. */
    public DirectorySessionRuntimeBuilder setting(String name, Object setting) {
        sessionRuntimeBuilder.setting(name, setting);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#inputGuard}. */
    public DirectorySessionRuntimeBuilder inputGuard(InputGuard guard) {
        sessionRuntimeBuilder.inputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#outputGuard}. */
    public DirectorySessionRuntimeBuilder outputGuard(OutputGuard guard) {
        sessionRuntimeBuilder.outputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptRenderer}. */
    public DirectorySessionRuntimeBuilder promptRenderer(PromptRenderer renderer) {
        sessionRuntimeBuilder.promptRenderer(renderer);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptVariable}. */
    public DirectorySessionRuntimeBuilder promptVariable(String name, Supplier<?> value) {
        sessionRuntimeBuilder.promptVariable(name, value);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#permissionMode}: for a tool neither the settings files nor {@link #permissionRule} decide. */
    public DirectorySessionRuntimeBuilder permissionMode(PermissionMode mode) {
        sessionRuntimeBuilder.permissionMode(mode);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#build}: {@link #install()}, then {@link SessionRuntime#start()}.
     *
     * @throws IllegalStateException when nothing provides a model, when the home's settings file is
     *                               malformed, has a field of the wrong type, or names a model none
     *                               of the configs given to {@link #model} is called
     */
    public SessionRuntime build() {
        SessionRuntime runtime = install();
        runtime.start();
        return runtime;
    }

    /** As {@link SessionRuntimeBuilder#install}: the runtime installed, not started. */
    public SessionRuntime install() {
        checkModelOfSettingsFile();
        sessionRuntimeBuilder.dataDirectory(home.resolve("data"))
                // In a session, the tools work in the session's working directory.
                .builtInTools(BuiltInTools.all())
                .runtimePlugin(new DirectoryPromptPlugin())
                .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, home.toString())
                .runtimePlugin(new SkillFilePlugin())
                .setting(SkillFilePlugin.USER_SKILLS, home.resolve("skills").toString())
                .runtimePlugin(new SettingsFilePlugin())
                .setting(SettingsFilePlugin.USER_SETTINGS, home.toString())
                .runtimePlugin(new ProjectAgentPlugin())
                // After the project's: a project's agent of the same name stands in for the user's.
                .runtimePlugin(new UserAgentPlugin())
                .setting(UserAgentPlugin.USER_AGENTS, home.resolve("agents").toString());
        plugins.forEach(sessionRuntimeBuilder::plugin);
        return sessionRuntimeBuilder.install();
    }

    /** Where the configs are known, a model the settings file names must be one of them: said now, not at the first turn. */
    private void checkModelOfSettingsFile() {
        SettingsFilePlugin.modelAmong(home, configNames);
    }
}

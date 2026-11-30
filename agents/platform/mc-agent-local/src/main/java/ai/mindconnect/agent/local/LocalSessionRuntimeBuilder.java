package ai.mindconnect.agent.local;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.out.InputGuard;
import ai.mindconnect.agent.session.api.port.out.OutputGuard;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.Setting;

/**
 * The session runtime for one person on one machine, everything under one home directory: the
 * user's {@code AGENTS.md}, their skills in {@code skills/}, their agents in {@code agents/}, their
 * permission rules and model settings in {@code settings.json} and the sessions on files in
 * {@code data/}. Every session reads the files around it — the {@code AGENTS.md},
 * {@code .mindconnect/skills}, {@code .mindconnect/agents} and {@code .mindconnect/settings.json} of
 * its working directory — and the built-in tools work there. The project's agent or skill of a name
 * wins over the home's; the project's settings may only narrow. The user is
 * {@code SessionSpec.LOCAL_USER}, the one a session opened with {@code SessionSpec.of(agent)}
 * belongs to.
 *
 * <p>What a program adds in code comes on top: its own tools, skills, plugins, guards and settings.
 * Some methods of {@code SessionRuntimeBuilder} are not here, each for a reason: there is no
 * {@code mcpServer}, since the MCP client is a foreign library this module does not bring; no
 * {@code tools(BuiltInTools)}, since every built-in tool is already on; no {@code approvalMemory},
 * since "allow for good" is kept in the home's settings file; and no {@code skillResolver},
 * {@code agentResolver} or {@code registry}. A program that needs one of those puts its runtime
 * together with {@code SessionRuntimeBuilder}.
 *
 * <pre>{@code
 * try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().model(config).subAgent(reviewer).build()) {
 *     Session session = runtime.sessionService().open(SessionSpec.of(coder).inDirectory(project));
 * }
 * }</pre>
 */
public final class LocalSessionRuntimeBuilder {

    /** The home unless {@link #home} says otherwise. */
    public static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), ".mindconnect");

    /** What {@link #build} sets from the home; the home is moved with {@link #home}, not with a setting. */
    private static final Set<Setting<?>> HOME_SETTINGS = Set.of(InstallationSetting.DATA_DIRECTORY,
            DirectoryPromptPlugin.USER_INSTRUCTIONS, SkillFilePlugin.USER_SKILLS, SettingsFilePlugin.USER_SETTINGS,
            UserAgentPlugin.USER_AGENTS);

    private final SessionRuntimeBuilder sessions = new SessionRuntimeBuilder();
    private final List<String> configNames = new ArrayList<>();
    /** Handed to the inner builder after the plugins of the home, so a service one provides replaces theirs. */
    private final List<Plugin> plugins = new ArrayList<>();
    private Path home = DEFAULT_HOME;

    /** As {@link SessionRuntimeBuilder#model}; needs {@code mc-llm-model-standard} on the class path. */
    public LocalSessionRuntimeBuilder model(LlmConfig... config) {
        sessions.model(config);
        for (LlmConfig each : config) {
            configNames.add(each.name());
        }
        return this;
    }

    /** As {@link SessionRuntimeBuilder#chatGateway}. */
    public LocalSessionRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        sessions.chatGateway(gateway);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#defaultModel}; the {@code model} of the home's settings file lies over it. */
    public LocalSessionRuntimeBuilder defaultModel(String configName) {
        sessions.defaultModel(configName);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#modelGateway}. */
    public LocalSessionRuntimeBuilder modelGateway(ModelGateway gateway) {
        sessions.modelGateway(gateway);
        return this;
    }

    /** Where the user's files and the data live; {@code ~/.mindconnect} unless said otherwise. */
    public LocalSessionRuntimeBuilder home(Path home) {
        this.home = home;
        return this;
    }

    /** As {@link SessionRuntimeBuilder#subAgent}: an agent the sessions' agents find by name. */
    public LocalSessionRuntimeBuilder subAgent(AgentDefinition agent) {
        sessions.subAgent(agent);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#permissionRule}; weaker than the rules of the settings files. */
    public LocalSessionRuntimeBuilder permissionRule(PermissionRule... rule) {
        sessions.permissionRule(rule);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#tool}, beside the built-in tools; a tool given here wins a name it
     * shares with a built-in one.
     */
    public LocalSessionRuntimeBuilder tool(Tool... tool) {
        sessions.tool(tool);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#toolResolver(ToolResolver)}, beside the built-in tools. */
    public LocalSessionRuntimeBuilder toolResolver(ToolResolver resolver) {
        sessions.toolResolver(resolver);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#toolResolver(SessionToolResolver...)}, beside the built-in tools. */
    public LocalSessionRuntimeBuilder toolResolver(SessionToolResolver... resolver) {
        sessions.toolResolver(resolver);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#skill}, beside the skills of the home and the project; a skill given
     * here wins a name it shares with one of theirs.
     */
    public LocalSessionRuntimeBuilder skill(SkillDefinition skill) {
        sessions.skill(skill);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#skillDirectory}: skills of another directory, beside the home's. */
    public LocalSessionRuntimeBuilder skillDirectory(Path directory) {
        sessions.skillDirectory(directory);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#agentDirectory}: agents of another directory, beside the home's. */
    public LocalSessionRuntimeBuilder agentDirectory(Path directory) {
        sessions.agentDirectory(directory);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#plugin}, installed after the plugins of the home: a service it
     * provides, such as a {@code SessionRepository}, replaces theirs; agents or skills it contributes
     * come below those of the files; what its {@code after} hook on {@code SessionHook.INSTRUCTIONS}
     * adds stands ahead of the user's and the project's {@code AGENTS.md}, the more specific last.
     */
    public LocalSessionRuntimeBuilder plugin(Plugin plugin) {
        plugins.add(plugin);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#without}: leaves a default plugin out, also one of the home's,
     * such as {@code SessionTitleGeneratorPlugin}.
     */
    public LocalSessionRuntimeBuilder without(Class<? extends Plugin> plugin) {
        sessions.without(plugin);
        return this;
    }

    /**
     * As {@link SessionRuntimeBuilder#setting}, except for the settings that say where the home's files
     * are: those follow {@link #home}.
     *
     * @throws IllegalArgumentException for a setting of the home, such as the data directory
     */
    public <T> LocalSessionRuntimeBuilder setting(Setting<T> setting, T value) {
        if (HOME_SETTINGS.contains(setting)) {
            throw new IllegalArgumentException("The setting " + setting.key() + " follows the home: call home(Path)");
        }
        sessions.setting(setting, value);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#inputGuard}. */
    public LocalSessionRuntimeBuilder inputGuard(InputGuard guard) {
        sessions.inputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#outputGuard}. */
    public LocalSessionRuntimeBuilder outputGuard(OutputGuard guard) {
        sessions.outputGuard(guard);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptRenderer}. */
    public LocalSessionRuntimeBuilder promptRenderer(PromptRenderer renderer) {
        sessions.promptRenderer(renderer);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#promptVariable}. */
    public LocalSessionRuntimeBuilder promptVariable(String name, Supplier<?> value) {
        sessions.promptVariable(name, value);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#unruledTools}: for a tool neither the settings files nor {@link #permissionRule} cover. */
    public LocalSessionRuntimeBuilder unruledTools(PermissionEffect effect) {
        sessions.unruledTools(effect);
        return this;
    }

    /**
     * @throws IllegalStateException when nothing provides a model, when the home's settings file is
     *                               malformed, has a field of the wrong type, or names a model none
     *                               of the configs given to {@link #model} is called
     */
    public SessionRuntime build() {
        checkModelOfSettingsFile();
        sessions.setting(InstallationSetting.DATA_DIRECTORY, home.resolve("data"))
                .plugin(new FileSessionRepositoryPlugin())
                // In a session, the tools work in the session's working directory.
                .tools(BuiltInTools.all())
                .plugin(new DirectoryPromptPlugin())
                .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, home.toString())
                .plugin(new SkillFilePlugin())
                .setting(SkillFilePlugin.USER_SKILLS, home.resolve("skills").toString())
                .plugin(new SettingsFilePlugin())
                .setting(SettingsFilePlugin.USER_SETTINGS, home.toString())
                .plugin(new ProjectAgentPlugin())
                // After the project's: a project's agent of the same name stands in for the user's.
                .plugin(new UserAgentPlugin())
                .setting(UserAgentPlugin.USER_AGENTS, home.resolve("agents").toString());
        plugins.forEach(sessions::plugin);
        return sessions.build();
    }

    /** Where the configs are known, a model the settings file names must be one of them: said now, not at the first turn. */
    private void checkModelOfSettingsFile() {
        Optional<String> model = SettingsFilePlugin.model(home);
        if (model.isPresent() && !configNames.isEmpty() && !configNames.contains(model.get())) {
            throw new IllegalStateException("The settings file " + home.resolve(SettingsFilePlugin.FILE_NAME)
                    + " names the model \"" + model.get() + "\", but the configs given to model(LlmConfig...) are "
                    + configNames);
        }
    }
}

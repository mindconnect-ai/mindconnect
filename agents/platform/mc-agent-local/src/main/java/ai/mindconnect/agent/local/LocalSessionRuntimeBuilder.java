package ai.mindconnect.agent.local;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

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
 * <pre>{@code
 * try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().model(config).agent(coder).build()) {
 *     Session session = runtime.sessionService().open(SessionSpec.of(coder).inDirectory(project));
 * }
 * }</pre>
 */
public final class LocalSessionRuntimeBuilder {

    /** The home unless {@link #home} says otherwise. */
    public static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), ".mindconnect");

    private final SessionRuntimeBuilder sessions = new SessionRuntimeBuilder();
    private final List<String> configNames = new ArrayList<>();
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

    /** As {@link SessionRuntimeBuilder#agent}: an agent the sessions' agents find by name. */
    public LocalSessionRuntimeBuilder agent(AgentDefinition agent) {
        sessions.agent(agent);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#permissionRule}; weaker than the rules of the settings files. */
    public LocalSessionRuntimeBuilder permissionRule(PermissionRule... rule) {
        sessions.permissionRule(rule);
        return this;
    }

    /**
     * @throws IllegalStateException when nothing provides a model, when the home's settings file is
     *                               malformed, has a field of the wrong type, or names a model none
     *                               of the configs given to {@link #model} is called
     */
    public SessionRuntime build() {
        checkModelOfSettingsFile();
        return sessions.setting(InstallationSetting.DATA_DIRECTORY, home.resolve("data"))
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
                .setting(UserAgentPlugin.USER_AGENTS, home.resolve("agents").toString())
                .build();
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

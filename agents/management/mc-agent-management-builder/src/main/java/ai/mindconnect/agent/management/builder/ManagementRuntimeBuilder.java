package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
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
 * <p>The files around a session — instruction files, skills, settings, a project's and the user's agents — are read only
 * where a method below switches them on: a server does not read the directories its users work in
 * unless it was told to.
 */
public final class ManagementRuntimeBuilder {

    private final SessionRuntimeBuilder sessions = new SessionRuntimeBuilder();
    private final ManagementPart part = new ManagementPart();

    /** As {@link SessionRuntimeBuilder#model}; needs {@code mc-llm-model-standard} on the class path. */
    public ManagementRuntimeBuilder model(LlmConfig... config) {
        sessions.model(config);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#chatGateway}. */
    public ManagementRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        sessions.chatGateway(gateway);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#defaultModel}. */
    public ManagementRuntimeBuilder defaultModel(String configName) {
        sessions.defaultModel(configName);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#modelGateway}. */
    public ManagementRuntimeBuilder modelGateway(ModelGateway gateway) {
        sessions.modelGateway(gateway);
        return this;
    }

    /**
     * Where the installation keeps its files, a folder per namespace below it: the one value of
     * every store's {@code data.base-dir}. Required.
     */
    public ManagementRuntimeBuilder dataDirectory(Path directory) {
        part.dataDirectory = directory;
        sessions.setting(InstallationSetting.DATA_DIRECTORY, directory);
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

    /** As {@link SessionRuntimeBuilder#agent}: an agent the sessions' agents find by name, beside the stored ones. */
    public ManagementRuntimeBuilder agent(AgentDefinition agent) {
        sessions.agent(agent);
        return this;
    }

    /**
     * Tools in the tool registry, beside the ones of the class path: offered to an agent that names
     * one, and switched on for one user alone through the user's own tools; tool settings and
     * permission rules apply to them as to any registry tool. Unlike {@link SessionRuntimeBuilder#tool},
     * which offers a tool to the agents that name it and nothing more.
     *
     * <p>{@link #build()} fails when a tool of the class path has the same name.
     */
    public ManagementRuntimeBuilder registryTool(Tool... tool) {
        part.registryTools.addAll(List.of(tool));
        return this;
    }

    /** As {@link SessionRuntimeBuilder#permissionRule}. */
    public ManagementRuntimeBuilder permissionRule(PermissionRule... rule) {
        sessions.permissionRule(rule);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#plugin}; installed after the installation's own. */
    public ManagementRuntimeBuilder plugin(Plugin plugin) {
        part.plugins.add(plugin);
        return this;
    }

    /** As {@link SessionRuntimeBuilder#setting}. */
    public <T> ManagementRuntimeBuilder setting(Setting<T> setting, T value) {
        sessions.setting(setting, value);
        return this;
    }

    /**
     * @throws IllegalStateException without a data directory, or when nothing provides a model
     * @throws IllegalArgumentException when a {@link #registryTool} has the name of a tool of the class path
     */
    public ManagementRuntime build() {
        return ManagementRuntimeFactory.create(sessions, part);
    }
}

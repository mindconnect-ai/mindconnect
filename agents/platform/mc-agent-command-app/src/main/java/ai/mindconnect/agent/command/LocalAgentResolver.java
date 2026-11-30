package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.api.domain.SessionAgent;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;

/**
 * The agent a session is opened with, by name: the project's agent of that name in the working
 * directory, else the user's of that name in the home's {@code agents/}, else the stored agent of
 * that name, else — for {@link #DEFAULT_AGENT} — the built-in assistant. Looked up once, when the
 * session is opened: a session keeps an agent file's definition as it was found, and follows a
 * stored agent as it stands when a turn begins.
 */
final class LocalAgentResolver {

    /** The agent used when none is named: enough to look around a project and change it. */
    static final String DEFAULT_AGENT = "assistant";

    private static final AgentDefinition BUILT_IN = new AgentDefinition(DEFAULT_AGENT,
            "A coding assistant working in the project directory.",
            "You are a coding assistant working in the user's project directory. Look at the files "
                    + "before you answer questions about them, and say what you changed.",
            ModelSettings.NONE,
            ToolBinding.allOf("file_read", "file_write", "file_list", "grep", "ask_user"),
            30, Map.of());

    private final Path home;
    private final AgentManagement agents;

    LocalAgentResolver(Path home, AgentManagement agents) {
        this.home = home;
        this.agents = agents;
    }

    /** @throws CommandException if there is no agent of that name */
    SessionAgent resolve(String name, Path workingDirectory) {
        return new DirectoryAgentResolver(workingDirectory.resolve(ProjectAgentPlugin.AGENT_DIRECTORY)).resolve(name)
                .or(() -> new DirectoryAgentResolver(home.resolve("agents")).resolve(name))
                .<SessionAgent>map(definition -> new SessionAgent.Own(definition, null))
                .or(() -> agents.findByName(name).map(stored -> new SessionAgent.Ref(stored.id())))
                .or(() -> DEFAULT_AGENT.equals(name) ? Optional.of(new SessionAgent.Own(BUILT_IN, null)) : Optional.empty())
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "There is no agent " + name));
    }
}

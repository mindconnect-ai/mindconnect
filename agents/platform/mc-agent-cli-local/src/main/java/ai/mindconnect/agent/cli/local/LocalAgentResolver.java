package ai.mindconnect.agent.cli.local;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.directory.ProjectAgentPlugin;

/**
 * The agent a session of the harness runs on, by name: the project's agent of that name in the
 * working directory, else the user's of that name in the home's {@code agents/}, else a stored one, else — for {@link #DEFAULT_AGENT} — the built-in assistant.
 * Looked up once, when the session is opened: the session keeps the agent as it was found.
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

    private final AgentManagement stored;
    private final Path home;

    LocalAgentResolver(AgentManagement stored, Path home) {
        this.stored = stored;
        this.home = home;
    }

    /** @throws IllegalArgumentException if there is no agent of that name */
    AgentDefinition resolve(String name, Path workingDirectory) {
        return new DirectoryAgentResolver(workingDirectory.resolve(ProjectAgentPlugin.AGENT_DIRECTORY)).resolve(name)
                .or(() -> new DirectoryAgentResolver(home.resolve("agents")).resolve(name))
                .or(() -> stored.findByName(name).map(ManagedAgent::definition))
                .or(() -> DEFAULT_AGENT.equals(name) ? Optional.of(BUILT_IN) : Optional.empty())
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + name));
    }
}

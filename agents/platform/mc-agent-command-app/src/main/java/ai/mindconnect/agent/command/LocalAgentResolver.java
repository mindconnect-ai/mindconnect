package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;

/**
 * The agents a session can be opened with, by name: the project's agents in the working directory,
 * then the user's in the home's {@code agents/}, then the stored agents, then the built-in
 * {@link #DEFAULT_AGENT}. The first of a name is the one a session is opened with; a later one of
 * the same name is shadowed by it. Looked up by name when the session is opened; from then on a
 * session follows its agent where it was found ({@link #current}): a stored agent as last edited, an
 * agent file as it reads before each turn, the built-in one as this program has it.
 */
final class LocalAgentResolver {

    /** The agent used when none is named: enough to look around a project and change it. */
    static final String DEFAULT_AGENT = "assistant";

    static final String PROJECT = "project";
    static final String HOME = "home";
    static final String STORED = "stored";
    static final String BUILT_IN_SOURCE = "built-in";

    /**
     * The session metadata that says where the agent of a session on a definition of its own was
     * found: {@link #PROJECT}, {@link #HOME} or {@link #BUILT_IN_SOURCE}.
     */
    static final String SOURCE_METADATA = "agentSource";

    /**
     * The tools of a coding harness; what cannot be taken back by reading again asks first
     * ({@link RuntimeOpener}). The sub-agent tools and the skill tool need no naming: they are offered
     * once there is a project's or the home's agent to hand a task to, or a skill to load.
     */
    private static final AgentDefinition BUILT_IN = new AgentDefinition(DEFAULT_AGENT,
            "A coding assistant working in the project directory.",
            "You are a coding assistant working in the user's project directory. Look at the files "
                    + "before you answer questions about them, and say what you changed.",
            ModelSettings.NONE,
            ToolBinding.allOf("file_read", "file_write", "file_edit", "file_list", "grep", "glob", "bash",
                    "ask_user"),
            30, Map.of());

    /**
     * An agent as it was found.
     *
     * @param source   where: {@link #PROJECT}, {@link #HOME}, {@link #STORED} or {@link #BUILT_IN_SOURCE}
     * @param stored   the stored agent; {@code null} for every other source
     * @param shadowed whether an agent of the same name found before it is the one a session gets
     */
    record FoundAgent(AgentDefinition definition, String source, ManagedAgent stored, boolean shadowed) {
    }

    private final Path home;
    private final AgentManagement agentManagement;

    LocalAgentResolver(Path home, AgentManagement agentManagement) {
        this.home = home;
        this.agentManagement = agentManagement;
    }

    /** Every agent, in the order they are looked up in. */
    List<FoundAgent> all(Path workingDirectory) {
        List<FoundAgent> found = new ArrayList<>();
        new DirectoryAgentResolver(workingDirectory.resolve(ProjectAgentPlugin.AGENT_DIRECTORY)).all()
                .forEach(agent -> add(found, agent, PROJECT, null));
        new DirectoryAgentResolver(home.resolve("agents")).all().forEach(agent -> add(found, agent, HOME, null));
        agentManagement.list().forEach(stored -> add(found, stored.definition(), STORED, stored));
        add(found, BUILT_IN, BUILT_IN_SOURCE, null);
        return found;
    }

    /** The agent of that name a session is opened with; empty when there is none. */
    Optional<FoundAgent> find(String name, Path workingDirectory) {
        return all(workingDirectory).stream()
                .filter(agent -> !agent.shadowed() && agent.definition().name().equalsIgnoreCase(name))
                .findFirst();
    }

    /** @throws CommandException if there is no agent of that name */
    FoundAgent resolve(String name, Path workingDirectory) {
        return find(name, workingDirectory)
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "There is no agent " + name));
    }

    /**
     * The agent file or built-in agent of the session's {@link #SOURCE_METADATA} as it reads now: the
     * project's in the session's working directory, or the home's, of the name the session's agent
     * has. Empty for a session on a stored agent, which the session management follows itself, for
     * one opened without the metadata, and when the file is gone or cannot be read: the session then
     * keeps the definition it last ran on.
     */
    Optional<AgentDefinition> current(Session session) {
        Object source = session.metadata().get(SOURCE_METADATA);
        String name = session.agent().name();
        if (PROJECT.equals(source) && session.metadata().get(Session.WORKING_DIRECTORY) instanceof String directory) {
            return new DirectoryAgentResolver(Path.of(directory).resolve(ProjectAgentPlugin.AGENT_DIRECTORY))
                    .resolve(name);
        }
        if (HOME.equals(source)) {
            return new DirectoryAgentResolver(home.resolve("agents")).resolve(name);
        }
        return BUILT_IN_SOURCE.equals(source) ? Optional.of(BUILT_IN) : Optional.empty();
    }

    private static void add(List<FoundAgent> found, AgentDefinition agent, String source, ManagedAgent stored) {
        boolean shadowed = found.stream().anyMatch(before -> before.definition().name().equalsIgnoreCase(agent.name()));
        found.add(new FoundAgent(agent, source, stored, shadowed));
    }
}

package ai.mindconnect.agent.cli.local.file;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.capabilities.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.capabilities.subagent.SessionAgentResolver;

/**
 * Agents as files: {@code .mc/agents/<name>.md} in the working directory,
 * then in the home — the first that has the file wins, so a project can
 * replace an agent the user has at home.
 *
 * <pre>
 * ---
 * description: Researches one question in the project's files.
 * model: research-model
 * tools: search_files, read_file
 * agents: fact-checker
 * maxRounds: 6
 * ---
 * You research one question. …
 * </pre>
 *
 * <p>The file name is the agent's name; the body is its instructions. Read
 * on every lookup: an agent edited while the harness runs is the agent the
 * next turn gets.
 */
public final class FileAgentResolver implements SessionAgentResolver {

    private final HarnessDirectories directories;

    public FileAgentResolver(HarnessDirectories directories) {
        this.directories = directories;
    }

    @Override
    public AgentResolver forSession(Session session) {
        return in(directories.configDirectories(session));
    }

    /** The agents of the {@code .mc} folders, the first folder that has an agent winning its name. */
    public static AgentResolver in(List<Path> configDirectories) {
        return AgentResolver.firstOf(configDirectories.stream()
                .<AgentResolver>map(config -> new DirectoryAgentResolver(config.resolve("agents")))
                .toList());
    }
}

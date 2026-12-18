package ai.mindconnect.agent.session.directory;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;

/**
 * The agents a user keeps in their own directory, {@code <name>.md} each in
 * the format of {@link ProjectAgentFiles}, there in every session of theirs.
 * Narrowed the same way: a file in a home directory grants no tool the caller
 * lacks. Read anew on every call.
 */
final class UserAgentFiles implements SessionSubAgentSource {

    /** Where an agent or a skill of the user's own directory is said to come from. */
    static final String ORIGIN = "the user's home";

    private final Path directory;

    UserAgentFiles(Path directory) {
        this.directory = directory;
    }

    @Override
    public List<AgentDefinition> subAgents(AgentDefinition caller, Session session) {
        return new DirectoryAgentResolver(directory, AgentSource.USER, UserPath.shown(directory),
                () -> caller.modelSettings().model()).all().stream()
                .map(file -> ProjectAgentFiles.narrowed(file, caller)
                        .withMetadata(SubAgentToolResolver.ORIGIN, ORIGIN))
                .toList();
    }
}

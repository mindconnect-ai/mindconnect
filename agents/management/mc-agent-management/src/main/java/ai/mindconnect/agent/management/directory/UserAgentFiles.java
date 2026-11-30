package ai.mindconnect.agent.management.directory;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.out.SessionSubAgentSource;

/**
 * The agents a user keeps in their own directory, {@code <name>.md} each in
 * the format of {@link ProjectAgentFiles}, there in every session of theirs.
 * Narrowed the same way: a file in a home directory grants no tool the caller
 * lacks. Read anew on every call.
 */
final class UserAgentFiles implements SessionSubAgentSource {

    private final Path directory;

    UserAgentFiles(Path directory) {
        this.directory = directory;
    }

    @Override
    public List<AgentDefinition> subAgents(AgentDefinition caller, Session session) {
        return new DirectoryAgentResolver(directory).all().stream()
                .map(file -> ProjectAgentFiles.narrowed(file, caller).with(SubAgentToolResolver.ORIGIN, "the user's home"))
                .toList();
    }
}

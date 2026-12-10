package ai.mindconnect.agent.command;

import java.nio.file.Path;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;

/**
 * {@code mc session open [--agent NAME] [--dir DIR]}: a session of the local user, working in the
 * directory the call was made in unless {@code --dir} names another; prints its id. A session on an
 * agent file or the built-in agent notes where it was found, so its turns follow it there
 * ({@link LocalAgentResolver#current}).
 *
 * @param directory {@code null} for the directory of the call
 */
record SessionOpenCommand(String agent, String directory) implements Command {

    static SessionOpenCommand read(Arguments arguments) {
        String agent = LocalAgentResolver.DEFAULT_AGENT;
        String directory = null;
        while (arguments.hasNext()) {
            String word = arguments.next("option");
            switch (word) {
                case "--agent" -> agent = arguments.next("agent name after --agent");
                case "--dir" -> directory = arguments.next("directory after --dir");
                default -> throw Arguments.unknown(word);
            }
        }
        return new SessionOpenCommand(agent, directory);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        Path working = context.directory(directory);
        LocalAgentResolver.FoundAgent found = context.agents().resolve(agent, working);
        SessionManagement sessionManagement = context.management().sessionManagement();
        ManagedSession session = found.stored() != null
                ? sessionManagement.createSession(sessionManagement.specOn(SessionSpec.LOCAL_USER, found.stored().id()).inDirectory(working))
                : sessionManagement.createSession(SessionSpec.of(found.definition()).inDirectory(working)
                        .withMetadata(LocalAgentResolver.SOURCE_METADATA, found.source()));
        return CommandResult.done(session.id().value(), SessionSummary.of(session, sessionManagement));
    }
}

package ai.mindconnect.agent.command;

import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import java.nio.file.Path;

import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.domain.SessionAgent;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/**
 * {@code mc session open [--agent NAME] [--dir DIR]}: a session of the local user, working in the
 * directory the call was made in unless {@code --dir} names another; prints its id.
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
        SessionAgent resolved = context.agents().resolve(agent, working);
        SessionManagement sessions = context.runtime().sessionManagement();
        ManagedSession session = resolved instanceof SessionAgent.Ref stored
                ? sessions.open(SessionSpec.of(SessionSpec.LOCAL_USER).inDirectory(working), stored.id())
                : sessions.open(SessionSpec.of(((SessionAgent.Own) resolved).definition()).inDirectory(working));
        return CommandResult.done(session.id().value(),
                SessionSummary.of(session, context.runtime().sessionManagement()));
    }
}

package ai.mindconnect.agent.command;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.domain.SessionAgent;
import ai.mindconnect.agent.management.api.domain.SessionDirectories;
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
        Path working = directory == null ? context.workingDirectory()
                : context.workingDirectory().resolve(directory).normalize();
        if (!Files.isDirectory(working)) {
            throw CommandException.of(ExitCode.WRONG_CALL, "There is no directory " + working);
        }
        SessionAgent resolved = new LocalAgentResolver(context.home(), context.runtime().agentManagement())
                .resolve(agent, working);
        ManagedSession session = context.runtime().sessionManagement().open(SessionSpec.LOCAL_USER, null, resolved,
                null, new SessionDirectories(working.toString(), List.of()));
        return CommandResult.done(session.id().value(),
                SessionSummary.of(session, context.runtime().sessionManagement()));
    }
}

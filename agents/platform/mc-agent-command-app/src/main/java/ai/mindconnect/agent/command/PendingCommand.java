package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Map;

/**
 * {@code mc pending <session>}: what waits for an answer in the session and the sessions beneath it.
 * Ends as a turn that waits does when something is open, so a script can branch without reading the output.
 */
record PendingCommand(String sessionId) implements Command {

    static PendingCommand read(Arguments arguments) {
        PendingCommand command = new PendingCommand(arguments.next("session id"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        List<OpenInterruption> open = context.runtime().sessionRuntime().turnService()
                .openInterruptions(context.session(sessionId).id()).stream().map(OpenInterruption::of).toList();
        return new CommandResult(open.isEmpty() ? ExitCode.DONE : ExitCode.WAITING,
                String.join(System.lineSeparator(), open.stream().map(OpenInterruption::line).toList()),
                Map.of("sessionId", sessionId, "interruptions", open));
    }
}

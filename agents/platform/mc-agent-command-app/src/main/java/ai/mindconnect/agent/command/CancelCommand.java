package ai.mindconnect.agent.command;

import java.util.Map;

import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/** {@code mc cancel <session>}: ends the session's unfinished turn — one that waits for an answer, typically. */
record CancelCommand(String sessionId) implements Command {

    static CancelCommand read(Arguments arguments) {
        CancelCommand command = new CancelCommand(arguments.next("session id"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        TurnService turns = context.runtime().sessionRuntime().turnService();
        Turn unfinished = context.runtime().sessionRuntime().unfinishedTurn(context.session(sessionId))
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId + " has no unfinished turn"));
        turns.cancel(unfinished.id());
        return CommandResult.done("cancelled " + unfinished.id().value(),
                Map.of("sessionId", sessionId, "turnId", unfinished.id().value(), "cancelled", true));
    }
}

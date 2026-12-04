package ai.mindconnect.agent.command;

import java.util.Map;

import ai.mindconnect.agent.session.domain.Turn;

/** {@code mc cancel <session>}: ends the session's unfinished turn — one that waits for an answer, typically. */
record CancelCommand(String sessionId) implements Command {

    static CancelCommand read(Arguments arguments) {
        CancelCommand command = new CancelCommand(arguments.next("session id"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        Turn unfinished = context.turnService().findUnfinishedTurn(context.session(sessionId).id())
                .orElseThrow(() -> CommandException.of(ExitCode.NOT_FOUND, "Session " + sessionId + " has no unfinished turn"));
        context.runtime().turnService().cancel(unfinished.id());
        return CommandResult.done("cancelled " + unfinished.id().value(),
                Map.of("sessionId", sessionId, "turnId", unfinished.id().value(), "cancelled", true));
    }
}

package ai.mindconnect.agent.command;

import java.util.Map;

/** {@code mc session delete <id>}: the session with what was said in it and every session under it. */
record SessionDeleteCommand(String sessionId) implements Command {

    static SessionDeleteCommand read(Arguments arguments) {
        SessionDeleteCommand command = new SessionDeleteCommand(arguments.next("session id"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        context.management().sessionManagement().delete(context.managedSession(sessionId).id());
        return CommandResult.done("deleted " + sessionId, Map.of("sessionId", sessionId, "deleted", true));
    }
}

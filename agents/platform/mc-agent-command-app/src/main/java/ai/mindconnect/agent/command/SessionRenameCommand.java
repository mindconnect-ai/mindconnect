package ai.mindconnect.agent.command;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;

/** {@code mc session rename <id> <title>}. */
record SessionRenameCommand(String sessionId, String title) implements Command {

    static SessionRenameCommand read(Arguments arguments) {
        SessionRenameCommand command = new SessionRenameCommand(arguments.next("session id"), arguments.next("title"));
        arguments.requireEnd();
        return command;
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessionManagement = context.management().sessionManagement();
        ManagedSession renamed = sessionManagement.rename(context.managedSession(sessionId).id(), title);
        return CommandResult.done(renamed.id().value() + "  " + renamed.title().orElse(""), SessionSummary.of(renamed, sessionManagement));
    }
}

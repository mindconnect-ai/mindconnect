package ai.mindconnect.agent.command;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;

/**
 * {@code mc session fork <id> [--child]}: a new session that starts with everything said so far;
 * with {@code --child} opened under the source. Prints the new session's id.
 */
record SessionForkCommand(String sessionId, boolean child) implements Command {

    static SessionForkCommand read(Arguments arguments) {
        String sessionId = arguments.next("session id");
        boolean child = arguments.nextIs("--child");
        arguments.requireEnd();
        return new SessionForkCommand(sessionId, child);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessionManagement = context.management().sessionManagement();
        ManagedSession source = context.managedSession(sessionId);
        ManagedSession fork = child ? sessionManagement.forkAsChild(source.id()) : sessionManagement.fork(source.id());
        return CommandResult.done(fork.id().value(), SessionSummary.of(fork, sessionManagement));
    }
}

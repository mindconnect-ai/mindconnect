package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;

/**
 * {@code mc session list [--children ID]}: the local user's sessions that stand under no other,
 * newest first; with {@code --children} the sessions directly under that one — its sub-agents' and
 * its forks taken as children — oldest first.
 *
 * @param parentId {@code null} for the sessions at the top
 */
record SessionListCommand(String parentId) implements Command {

    static SessionListCommand read(Arguments arguments) {
        String parentId = arguments.nextIs("--children") ? arguments.next("session id after --children") : null;
        arguments.requireEnd();
        return new SessionListCommand(parentId);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessionManagement = context.management().sessionManagement();
        List<ManagedSession> found = parentId == null ? sessionManagement.getSessions(SessionSpec.LOCAL_USER)
                : sessionManagement.getChildSessions(context.managedSession(parentId).id());
        List<SessionSummary> listed = found.stream().map(session -> SessionSummary.of(session, sessionManagement)).toList();
        return CommandResult.done(String.join(System.lineSeparator(), listed.stream().map(SessionSummary::line).toList()),
                Map.of("sessions", listed));
    }
}

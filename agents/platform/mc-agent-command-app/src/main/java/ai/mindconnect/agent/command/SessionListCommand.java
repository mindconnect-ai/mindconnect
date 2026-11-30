package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/** {@code mc session list}: the local user's sessions that stand under no other, newest first. */
record SessionListCommand() implements Command {

    static SessionListCommand read(Arguments arguments) {
        arguments.requireEnd();
        return new SessionListCommand();
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessions = context.runtime().sessionManagement();
        List<SessionSummary> listed = sessions.list(SessionSpec.LOCAL_USER).stream()
                .map(session -> SessionSummary.of(session, sessions)).toList();
        return CommandResult.done(String.join(System.lineSeparator(), listed.stream().map(SessionSummary::line).toList()),
                Map.of("sessions", listed));
    }
}

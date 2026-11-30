package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.management.api.domain.ManagedMessage;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;

/** {@code mc session show <id> [--messages]}: one session, with what was said in it where asked. */
record SessionShowCommand(String sessionId, boolean messages) implements Command {

    /** A message as {@code --messages} prints it. */
    record Message(int sequence, String type, String text) {

        static Message of(ManagedMessage stored) {
            return new Message(stored.sequence(), stored.message().type().name().toLowerCase(Locale.ROOT),
                    stored.message().text());
        }

        String line() {
            return "#" + sequence + " " + type + ": " + text;
        }
    }

    /** @param messages {@code null} without {@code --messages} */
    record Shown(SessionSummary session, List<Message> messages) {
    }

    static SessionShowCommand read(Arguments arguments) {
        String sessionId = arguments.next("session id");
        boolean messages = arguments.nextIs("--messages");
        arguments.requireEnd();
        return new SessionShowCommand(sessionId, messages);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessions = context.runtime().sessionManagement();
        ManagedSession session = context.managedSession(sessionId);
        SessionSummary summary = SessionSummary.of(session, sessions);
        List<Message> said = messages ? sessions.messages(session.id()).stream().map(Message::of).toList() : null;
        List<String> lines = new ArrayList<>(List.of(summary.lines()));
        if (said != null) {
            said.forEach(message -> lines.add(message.line()));
        }
        return CommandResult.done(String.join(System.lineSeparator(), lines), new Shown(summary, said));
    }
}

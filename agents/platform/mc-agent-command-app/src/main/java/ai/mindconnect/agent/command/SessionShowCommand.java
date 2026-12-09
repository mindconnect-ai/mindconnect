package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionService;

/**
 * {@code mc session show <id> [--messages]}: one session and the sessions directly under it, with
 * what was said in it where asked.
 */
record SessionShowCommand(String sessionId, boolean messages) implements Command {

    /**
     * A tool call a message is about.
     *
     * @param tool      {@code null} where the call is not among the session's messages
     * @param arguments what the model passed; {@code null} on a dispatch or a result, which name the call only
     */
    record CalledTool(String callId, String tool, Map<String, Object> arguments) {

        String words() {
            return callId + " " + tool + (arguments == null ? "" : " " + arguments);
        }
    }

    /**
     * A message as {@code --messages} prints it.
     *
     * @param calls the calls a tool call requests, or the one a dispatch, a result or a question is about; empty otherwise
     */
    record Message(long sequence, String type, String text, List<CalledTool> calls) {

        static Message of(ManagedMessage stored, Map<String, ToolCall> callsById) {
            TurnMessage message = stored.message();
            List<CalledTool> calls = switch (message.type()) {
                case TOOL_CALL -> message.toolCalls().stream()
                        .map(call -> new CalledTool(call.callId(), call.toolName(), call.arguments())).toList();
                case TOOL_DISPATCHED, TOOL_RESULT, INTERRUPTION -> {
                    String callId = String.valueOf(message.metadata().get("callId"));
                    ToolCall call = callsById.get(callId);
                    yield List.of(new CalledTool(callId, call == null ? null : call.toolName(), null));
                }
                default -> List.of();
            };
            return new Message(stored.sequence(), message.type().name().toLowerCase(Locale.ROOT), message.text(), calls);
        }

        String line() {
            List<String> words = new ArrayList<>(calls.stream().map(CalledTool::words).toList());
            if (!text.isEmpty()) {
                words.add(text);
            }
            return "#" + sequence + " " + type + ": " + String.join(" ", words);
        }
    }

    /**
     * @param messages {@code null} without {@code --messages}
     * @param children the sessions directly under it: its sub-agents' and its forks taken as children
     * @param usage    what its model calls used and cost
     */
    record Shown(SessionSummary session, List<Message> messages, List<SessionSummary> children,
                 SessionUsageSummary usage) {
    }

    static SessionShowCommand read(Arguments arguments) {
        String sessionId = arguments.next("session id");
        boolean messages = arguments.nextIs("--messages");
        arguments.requireEnd();
        return new SessionShowCommand(sessionId, messages);
    }

    @Override
    public CommandResult execute(CommandContext context) {
        SessionManagement sessionManagement = context.management().sessionManagement();
        ManagedSession session = context.managedSession(sessionId);
        SessionSummary summary = SessionSummary.of(session, sessionManagement);
        List<SessionSummary> children = sessionManagement.getChildren(session.id()).stream()
                .map(child -> SessionSummary.of(child, sessionManagement)).toList();
        List<Message> said = messages ? said(sessionManagement.getMessages(session.id())) : null;
        SessionUsageSummary usage = usage(context);
        List<String> lines = new ArrayList<>(List.of(summary.lines(), usage.lines()));
        if (!children.isEmpty()) {
            lines.add("children:");
            children.forEach(child -> lines.add("  " + child.line()));
        }
        if (said != null) {
            said.forEach(message -> lines.add(message.line()));
        }
        return CommandResult.done(String.join(System.lineSeparator(), lines), new Shown(summary, said, children, usage));
    }

    /** What the session used, with and without its child sessions, and what that cost at the home's prices. */
    private SessionUsageSummary usage(CommandContext context) {
        SessionService sessionService = context.sessionService();
        Session session = context.session(sessionId);
        SessionUsage usageWithChildren = sessionService.getUsageIncludingChildSessions(session.id());
        return SessionUsageSummary.of(sessionService.getUsage(session.id()), usageWithChildren,
                ConfiguredPrice.cost(context.home(), usageWithChildren));
    }

    private static List<Message> said(List<ManagedMessage> stored) {
        Map<String, ToolCall> callsById = stored.stream().flatMap(message -> message.message().toolCalls().stream())
                .collect(Collectors.toMap(ToolCall::callId, Function.identity(), (first, same) -> first));
        return stored.stream().map(message -> Message.of(message, callsById)).toList();
    }
}

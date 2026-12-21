package ai.mindconnect.agent.cli;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * The one status line of a turn's tool calls, which is written over each time: the calls that run
 * now, in the order they started. A single call shows what it was called with, several show their names.
 */
final class ToolCallLine {

    private static final int ARGUMENT_LENGTH = 60;

    private final Map<String, TurnEventView.ToolCallStarted> running = new LinkedHashMap<>();

    /** The line once this call runs too. */
    String started(TurnEventView.ToolCallStarted call) {
        running.put(call.callId(), call);
        return running();
    }

    /** The line once the call is over: how it came out, and what still runs beside it. */
    String ended(String callId, String outcome) {
        running.remove(callId);
        return running.isEmpty() ? outcome : outcome + "  " + running();
    }

    /** The call as it was started, or its tool alone when its start was not seen. */
    String label(String callId, String toolName) {
        TurnEventView.ToolCallStarted call = running.get(callId);
        return call == null ? toolName : label(call);
    }

    private String running() {
        String calls = running.size() == 1 ? label(running.values().iterator().next())
                : String.join(", ", running.values().stream().map(TurnEventView.ToolCallStarted::toolName).toList());
        return "⚙ " + calls + "…";
    }

    /** The tool with the first argument that says something, cut to what fits a line. */
    static String label(TurnEventView.ToolCallStarted call) {
        return call.arguments().values().stream()
                .filter(Objects::nonNull).map(Object::toString).filter(value -> !value.isEmpty())
                .findFirst()
                .map(value -> value.length() <= ARGUMENT_LENGTH ? value : value.substring(0, ARGUMENT_LENGTH) + "…")
                .map(value -> call.toolName() + "(" + value + ")")
                .orElse(call.toolName());
    }
}

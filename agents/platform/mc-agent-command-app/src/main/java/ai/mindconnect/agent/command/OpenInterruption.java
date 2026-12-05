package ai.mindconnect.agent.command;

import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What a turn asks before it goes on, as {@code mc} prints it, in the words the REST API lists it
 * with: the {@code id} a script answers with {@code mc resume}, what is asked, the call that waits and
 * the session and turn that ask — a sub-agent's, too.
 *
 * @param details what whoever answers needs to know: for a {@code tool_approval} the
 *                {@code arguments} the tool runs with, for a {@code user_input} the {@code question}
 */
record OpenInterruption(String id, String kind, String toolName, Map<String, Object> details, String sessionId,
                        String turnId) {

    static OpenInterruption of(Interruption interruption) {
        return new OpenInterruption(interruption.id(), interruption.kind(), interruption.call().toolName(),
                interruption.details(), interruption.sessionId().value(), interruption.turnId().value());
    }

    String line() {
        Interruption asked = new Interruption(TurnId.of(turnId), SessionId.of(sessionId), kind,
                ToolCall.of(id, toolName, Map.of()), details, null, null);
        return "interruption " + id + ": " + kind + " " + toolName + " " + asked.runsWith() + " (session " + sessionId + ")"
                + asked.question().map(question -> System.lineSeparator() + "  question: " + question).orElse("");
    }
}

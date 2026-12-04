package ai.mindconnect.agent.command;

import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;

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
        Object question = details.get(Interruption.QUESTION);
        return "interruption " + id + ": " + kind + " " + toolName + " "
                + details.getOrDefault(Interruption.ARGUMENTS, Map.of()) + " (session " + sessionId + ")"
                + (question == null ? "" : System.lineSeparator() + "  question: " + question);
    }
}

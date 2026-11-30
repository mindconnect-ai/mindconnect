package ai.mindconnect.agent.command;

import java.util.Map;

import ai.mindconnect.agent.loop.domain.Interruption;

/**
 * What a turn asks before it goes on, as {@code mc} prints it: the {@code id} a script answers with
 * {@code mc resume}, the session that asks — a sub-agent's, too — and the call that waits.
 *
 * @param question what the agent asks the user; {@code null} for an approval
 */
record OpenInterruption(String id, String kind, String sessionId, String tool, Map<String, Object> arguments,
                        String question) {

    static OpenInterruption of(Interruption interruption) {
        return new OpenInterruption(interruption.id(), interruption.kind(), interruption.sessionId(),
                interruption.call().toolName(), interruption.call().arguments(),
                interruption.details().get("question") instanceof String question ? question : null);
    }

    String line() {
        return "interruption " + id + ": " + kind + " " + tool + " " + arguments + " (session " + sessionId + ")"
                + (question == null ? "" : System.lineSeparator() + "  question: " + question);
    }
}

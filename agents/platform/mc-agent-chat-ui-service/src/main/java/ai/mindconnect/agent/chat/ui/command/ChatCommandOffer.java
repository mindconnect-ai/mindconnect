package ai.mindconnect.agent.chat.ui.command;

/** Chat UI: one line of what the composer offers after a slash — what is typed, what it does and the group it is listed in. */
public record ChatCommandOffer(String value, String description, String group) {
}

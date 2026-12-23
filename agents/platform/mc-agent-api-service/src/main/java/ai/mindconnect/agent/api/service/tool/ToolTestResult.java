package ai.mindconnect.agent.api.service.tool;

/** What a test call of a tool answers: its output as {@code text}, or the {@code error} it failed with, and how long it took. */
public record ToolTestResult(boolean ok, String text, String error, long durationMillis) {
}

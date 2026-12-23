package ai.mindconnect.agent.api.service.namespace;

/** What a caller says to have a namespace made: its id, which is for good, and the name people read. */
public record NewNamespace(String id, String displayName) {
}

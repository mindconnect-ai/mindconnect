package ai.mindconnect.agent.admin.ui.namespace;

/** Namespaces: the CSRF token a plain HTML form posts along, as the field it goes in and its value. */
public record FormToken(String field, String value) {
}

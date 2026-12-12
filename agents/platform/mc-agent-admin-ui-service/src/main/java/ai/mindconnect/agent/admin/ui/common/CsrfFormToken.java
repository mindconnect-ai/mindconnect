package ai.mindconnect.agent.admin.ui.common;

/** Admin UI: the CSRF token a plain HTML form posts along, as the field it goes in and its value. */
public record CsrfFormToken(String field, String value) {
}

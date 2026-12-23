package ai.mindconnect.agent.api.service.connection;

/** What testing an account found, and the account as the test left it: a failed test marks it unusable. */
public record ConnectionTestView(boolean ok, String message, ConnectionView connection) {
}

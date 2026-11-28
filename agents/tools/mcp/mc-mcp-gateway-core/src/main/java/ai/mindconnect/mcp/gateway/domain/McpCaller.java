package ai.mindconnect.mcp.gateway.domain;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

/**
 * Who is calling, on whose behalf, and for how long the gateway keeps the
 * connections the call opens. Carried into every tool call so the gateway can
 * pick the right credentials, pool connections and write a useful audit trail.
 *
 * <p>Deliberately not a security token: in the in-process gateway the
 * caller and the gateway are the same JVM, so identity is a fact rather
 * than a claim. A remote gateway needs a token proving both the calling
 * runtime and this user — that is the trust boundary described in concept
 * 21 §5.5, and it does not exist yet.
 *
 * @param userId         the end user the call is made for; null when nobody is signed in
 * @param connectionKey  what the gateway pools connections by, until {@link
 *                       ai.mindconnect.mcp.gateway.port.out.McpGateway#release} for the same key:
 *                       a session's id in a session, the tool source's own key where no session is
 */
public record McpCaller(UserId userId, String connectionKey) {

    public McpCaller {
        if (connectionKey == null || connectionKey.isBlank()) {
            throw new IllegalArgumentException("connectionKey required");
        }
    }

    /** A call in a session: its connections live as long as the session's. */
    public static McpCaller inSession(UserId userId, SessionId sessionId) {
        return new McpCaller(userId, sessionId.value());
    }
}

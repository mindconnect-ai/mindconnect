package ai.mindconnect.agent.admin.ui.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Admin UI profile, provider sign-in: the attempt kept on the browser's session between sending it
 * to the provider and the callback.
 */
public record PendingAuthorization(
        String providerName,
        String connectionProvider,
        String state,
        String codeVerifier,
        String redirectUri,
        Instant startedAt,
        String connectionId
) implements Serializable {

    public static final Duration LIFETIME = Duration.ofMinutes(10);

    static final String SESSION_KEY = "mindconnect.oauth.pending";

    public PendingAuthorization {
        Objects.requireNonNull(providerName, "providerName");
        Objects.requireNonNull(state, "state");
    }

    public void rememberOn(HttpServletRequest request) {
        request.getSession(true).setAttribute(SESSION_KEY, this);
    }

    public static PendingAuthorization claim(HttpServletRequest request, String state, Instant now) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object stored = session.getAttribute(SESSION_KEY);
        session.removeAttribute(SESSION_KEY);
        if (!(stored instanceof PendingAuthorization pending)) {
            return null;
        }
        boolean matches = state != null && java.security.MessageDigest.isEqual(
                pending.state().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                state.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean fresh = pending.startedAt() != null
                && pending.startedAt().plus(LIFETIME).isAfter(now);
        return matches && fresh ? pending : null;
    }
}

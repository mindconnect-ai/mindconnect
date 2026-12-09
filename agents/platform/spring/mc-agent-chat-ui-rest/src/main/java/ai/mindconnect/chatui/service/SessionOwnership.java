package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agentrest.auth.Oversight;
import ai.mindconnect.agentrest.auth.SessionAccess;
import org.springframework.stereotype.Component;

import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Answers whether a session is the caller's chat. A session id travels in
 * URLs, logs and the DOM, so the id alone must not open a chat; a session that
 * is not the caller's is reported as not existing.
 *
 * <p>Whether a session is the caller's to chat in is the installation's access
 * policy's answer to {@code WRITE}, through {@link SessionAccess#owned}:
 * by the default rules their own session. The static checks for a caller that
 * holds the management itself compare the owner alone.
 *
 * <p>A channel ({@code msg-list-<sessionId>}) is owned exactly when the
 * session it names is.
 */
@Component
public class SessionOwnership {

    /** The channel prefix the chat page uses for its message list stream. */
    public static final String CHANNEL_PREFIX = "msg-list-";

    private final SessionAccess sessionAccess;

    public SessionOwnership(PluginRegistry registry) {
        this.sessionAccess = new SessionAccess(registry, new Oversight(registry, true));
    }

    /** The session, if the caller may chat in it; else empty, as for one that does not exist. */
    public Optional<ManagedSession> owned(SessionId sessionId, UserId user) {
        return sessionAccess.owned(sessionId, user);
    }

    /** As {@link #owned(SessionId, UserId)}, for a caller that holds the management itself. */
    public static Optional<ManagedSession> owned(SessionManagement sessionManagement, SessionId sessionId, UserId user) {
        return sessionManagement.findSession(sessionId).filter(session -> owns(session, user));
    }

    public Optional<ManagedSession> ownedByChannel(String channelId, UserId user) {
        return sessionIdOf(channelId).flatMap(id -> owned(id, user));
    }

    /** Whether {@code user}, the caller as {@code @CurrentUser} established it, owns the session; nobody owns nothing. */
    public static boolean owns(ManagedSession session, UserId user) {
        return user != null && session.isOwnedBy(user);
    }

    public static SessionId idOf(ManagedSession session) {
        return session.id();
    }

    public static String channelOf(SessionId sessionId) {
        return CHANNEL_PREFIX + sessionId.value();
    }

    /** The session a chat channel belongs to; empty for any other channel shape. */
    public static Optional<SessionId> sessionIdOf(String channelId) {
        if (channelId == null || !channelId.startsWith(CHANNEL_PREFIX)) {
            return Optional.empty();
        }
        try {
            return Optional.of(SessionId.of(channelId.substring(CHANNEL_PREFIX.length())));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

package ai.mindconnect.agent.chat.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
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
 * by the default rules their own session, and another user's only for an
 * overseer where the installation lets admins write into other users' sessions.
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
        this.sessionAccess = new SessionAccess(registry, new Oversight(registry));
    }

    /** The session, if the caller may chat in it; else empty, as for one that does not exist. */
    public Optional<ManagedSession> owned(SessionId sessionId, UserId user) {
        return sessionAccess.owned(sessionId, user);
    }

    public Optional<ManagedSession> ownedByChannel(String channelId, UserId user) {
        return sessionIdOf(channelId).flatMap(id -> owned(id, user));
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

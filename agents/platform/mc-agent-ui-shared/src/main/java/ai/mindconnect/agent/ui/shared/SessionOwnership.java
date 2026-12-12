package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.api.service.auth.SessionAccess;

import java.util.Optional;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Chat UI: decides whether a session or its message-list channel is the caller's chat; one that is
 * not is reported as not existing.
 */
public class SessionOwnership {

    public static final String CHANNEL_PREFIX = "msg-list-";

    private final SessionAccess sessionAccess;

    public SessionOwnership(PluginRegistry registry) {
        this.sessionAccess = new SessionAccess(registry, new Oversight(registry));
    }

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
